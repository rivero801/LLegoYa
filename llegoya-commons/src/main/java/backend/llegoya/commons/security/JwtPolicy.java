package backend.llegoya.commons.security;

import static backend.llegoya.commons.util.HeaderConstants.ROLE_OPERADOR_LOGISTICO;
import static backend.llegoya.commons.util.HeaderConstants.ROLE_REPARTIDOR;
import static backend.llegoya.commons.util.HeaderConstants.ROLE_ADMINISTRADOR;
import static backend.llegoya.commons.util.HeaderConstants.ROLE_INTERNAL_SERVICE;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;

@ConfigurationProperties("llegoya.security.jwt")
public record JwtPolicy(String issuer, String jwkSetUri, String functionalAudience, String technicalAudience,
                        String functionalClient, String entregasClient, String pedidosClient) {
    private static final Set<String> FUNCTIONAL_ROLES = Set.of(ROLE_OPERADOR_LOGISTICO, ROLE_REPARTIDOR, ROLE_ADMINISTRADOR);

    public JwtPolicy {
        issuer = defaultValue(issuer, "http://127.0.0.1:8083/realms/llegoya");
        jwkSetUri = defaultValue(jwkSetUri, issuer + "/protocol/openid-connect/certs");
        functionalAudience = defaultValue(functionalAudience, "llegoya-api");
        technicalAudience = defaultValue(technicalAudience, "llegoya-api-interna");
        functionalClient = defaultValue(functionalClient, "llegoya-web");
        entregasClient = defaultValue(entregasClient, "llegoya-interno");
        pedidosClient = defaultValue(pedidosClient, "llegoya-pedidos");
        if (functionalAudience.equals(technicalAudience)
                || Set.of(functionalClient, entregasClient, pedidosClient).size() != 3) {
            throw new IllegalArgumentException("Las audiencias y los clientes JWT deben ser distintos");
        }
    }

    public OAuth2TokenValidator<Jwt> validator(boolean allowTechnical) {
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), token -> {
            boolean allowedProfile = functional(token) || (allowTechnical && technical(token));
            if (token.getExpiresAt() != null && "Bearer".equals(token.getClaims().get("typ")) && allowedProfile) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        });
    }

    public Collection<GrantedAuthority> authorities(Jwt token) {
        if (!(token.getClaims().get("realm_access") instanceof Map<?, ?> realm)
                || !(realm.get("roles") instanceof Collection<?> roles)) {
            return List.of();
        }
        Set<String> allowed = functional(token) ? FUNCTIONAL_ROLES
                : technical(token) ? Set.of(ROLE_INTERNAL_SERVICE) : Set.of();
        return roles.stream().filter(String.class::isInstance).map(String.class::cast)
                .filter(allowed::contains).distinct()
                .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
    }

    private boolean functional(Jwt token) {
        return hasAudience(token, functionalAudience, technicalAudience)
                && functionalClient.equals(token.getClaims().get("azp"));
    }

    private boolean technical(Jwt token) {
        Object client = token.getClaims().get("azp");
        return hasAudience(token, technicalAudience, functionalAudience)
                && (entregasClient.equals(client) || pedidosClient.equals(client));
    }

    private static boolean hasAudience(Jwt token, String expected, String other) {
        List<String> audience = token.getAudience();
        return audience != null && audience.contains(expected) && !audience.contains(other);
    }

    private static String defaultValue(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
