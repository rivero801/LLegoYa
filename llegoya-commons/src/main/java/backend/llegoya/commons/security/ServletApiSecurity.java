package backend.llegoya.commons.security;

import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.commons.util.HeaderConstants;
import backend.llegoya.commons.util.PublicRequestPath;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.util.ServletRequestPathUtils;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(JwtPolicy.class)
public class ServletApiSecurity {
    @Bean
    JwtDecoder jwtDecoder(JwtPolicy policy) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(policy.jwkSetUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(policy.validator(true));
        return decoder;
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtDecoder decoder, JwtPolicy policy,
                                    ApiPolicy.Service service, JsonMapper mapper) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(policy::authorities);
        AuthenticationEntryPoint unauthenticated = (request, response, failure) ->
                writeError(mapper, request, response, SecurityErrors.authenticationStatus(failure), failure);
        AccessDeniedHandler forbidden = (request, response, failure) ->
                writeError(mapper, request, response, HttpStatus.FORBIDDEN, failure);

        var bearer = new DefaultBearerTokenResolver();
        return http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthenticated).accessDeniedHandler(forbidden))
                .authorizeHttpRequests(rules -> rules
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**", "/webjars/**").permitAll()
                        .anyRequest().access((authentication, context) -> {
                    var request = context.getRequest();
                    var path = ServletRequestPathUtils.hasParsedRequestPath(request)
                            ? ServletRequestPathUtils.getParsedRequestPath(request)
                            : ServletRequestPathUtils.parseAndCache(request);
                    return new AuthorizationDecision(ApiPolicy.direct(service, request.getMethod(),
                                    path.pathWithinApplication(), hasIds(request))
                            .map(operation -> ApiPolicy.permits(operation.access(), authentication.get(), policy))
                            .orElse(false));
                }))
                .oauth2ResourceServer(oauth -> oauth.bearerTokenResolver(request -> {
                            if (Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION)).size() > 1
                                    || request.getParameterMap().containsKey("access_token")) {
                                throw SecurityErrors.ambiguousBearer();
                            }
                            return bearer.resolve(request);
                        })
                        .authenticationEntryPoint(unauthenticated).accessDeniedHandler(forbidden)
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(converter)))
                .build();
    }

    private static boolean hasIds(HttpServletRequest request) {
        return "GET".equals(request.getMethod()) && request.getParameterMap().containsKey("ids");
    }

    private static void writeError(JsonMapper mapper, HttpServletRequest request, HttpServletResponse response,
                                   HttpStatus status, Exception failure) throws IOException {
        String correlation = CorrelationIdContext.getCurrentOrGenerate();
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HeaderConstants.CORRELATION_ID_HEADER, correlation);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, SecurityErrors.challenge(status, failure));
        String path = PublicRequestPath.sanitize(request.getRequestURI(), request.getContextPath());
        mapper.writeValue(response.getOutputStream(), SecurityErrors.response(status, path, correlation));
    }
}
