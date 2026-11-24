package backend.llegoya.gateway;

import backend.llegoya.commons.security.ApiPolicy;
import backend.llegoya.commons.security.JwtPolicy;
import backend.llegoya.commons.security.SecurityErrors;
import backend.llegoya.commons.util.HeaderConstants;
import backend.llegoya.commons.util.PublicRequestPath;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
@EnableConfigurationProperties(JwtPolicy.class)
class GatewaySecurity {
    private static final String OPERATION = GatewaySecurity.class.getName() + ".operation";
    private static final String DOCUMENTATION = GatewaySecurity.class.getName() + ".documentation";

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    WebFilter correlationAndExternalCatalog(JsonMapper mapper) {
        return (exchange, chain) -> {
            var request = exchange.getRequest();
            String header = HeaderConstants.CORRELATION_ID_HEADER;
            String correlation = SecurityErrors.correlationId(request.getHeaders().getFirst(header));
            exchange.getAttributes().put(header, correlation);
            var updated = exchange.mutate().request(request.mutate().headers(headers ->
                    headers.set(header, correlation)).build()).build();
            updated.getResponse().beforeCommit(() -> {
                updated.getResponse().getHeaders().set(header, correlation);
                return Mono.empty();
            });
            if (isDocumentationRequest(request.getMethod().name(), request.getPath().pathWithinApplication().value())) {
                updated.getAttributes().put(DOCUMENTATION, true);
                return chain.filter(updated).contextWrite(context -> context.put(header, correlation));
            }
            var operation = ApiPolicy.external(request.getMethod().name(), request.getPath().pathWithinApplication(),
                    request.getQueryParams().containsKey("ids"));
            if (operation.isEmpty()) {
                return writeError(mapper, updated, HttpStatus.NOT_FOUND, null);
            }
            updated.getAttributes().put(OPERATION, operation.get());
            return chain.filter(updated).contextWrite(context -> context.put(header, correlation));
        };
    }

    @Bean
    ReactiveJwtDecoder jwtDecoder(JwtPolicy policy) {
        var decoder = NimbusReactiveJwtDecoder.withJwkSetUri(policy.jwkSetUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(policy.validator(false));
        return decoder;
    }

    @Bean
    SecurityWebFilterChain apiGatewayChain(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
                                           JwtPolicy policy, JsonMapper mapper) {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(policy::authorities);
        var entryPoint = (org.springframework.security.web.server.ServerAuthenticationEntryPoint)
                (exchange, failure) -> writeError(mapper, exchange, SecurityErrors.authenticationStatus(failure), failure);
        var denied = (org.springframework.security.web.server.authorization.ServerAccessDeniedHandler)
                (exchange, failure) -> writeError(mapper, exchange, HttpStatus.FORBIDDEN, failure);

        var bearer = new ServerBearerTokenAuthenticationConverter();
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint).accessDeniedHandler(denied))
                .authorizeExchange(rules -> rules.anyExchange().access((authentication, context) -> {
                    ApiPolicy.Operation operation = context.getExchange().getAttribute(OPERATION);
                    if (operation == null) {
                        return Mono.just(new AuthorizationDecision(
                                Boolean.TRUE.equals(context.getExchange().getAttribute(DOCUMENTATION))));
                    }
                    return authentication.map(principal -> ApiPolicy.permits(operation.access(), principal, policy))
                            .defaultIfEmpty(operation.access() == ApiPolicy.Access.PUBLIC)
                            .map(AuthorizationDecision::new);
                }))
                .oauth2ResourceServer(oauth -> oauth.bearerTokenConverter(exchange -> {
                            var request = exchange.getRequest();
                            if (request.getHeaders().getOrEmpty(HttpHeaders.AUTHORIZATION).size() > 1
                                    || request.getQueryParams().containsKey("access_token")) {
                                return Mono.error(SecurityErrors.ambiguousBearer());
                            }
                            return bearer.convert(exchange);
                        }).authenticationEntryPoint(entryPoint).accessDeniedHandler(denied)
                        .jwt(jwt -> jwt.jwtDecoder(decoder)
                                .jwtAuthenticationConverter(new ReactiveJwtAuthenticationConverterAdapter(converter))))
                .build();
    }

    private static boolean isDocumentationRequest(String method, String path) {
        if (!"GET".equals(method)) {
            return false;
        }
        return path.equals("/swagger-ui.html") || path.startsWith("/swagger-ui/")
                || path.startsWith("/webjars/") || path.equals("/v3/api-docs/swagger-config")
                || path.equals("/openapi/pedidos") || path.equals("/openapi/entregas");
    }

    private static Mono<Void> writeError(JsonMapper mapper, ServerWebExchange exchange,
                                        HttpStatus status, Exception failure) {
        var response = exchange.getResponse();
        var request = exchange.getRequest();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        if (status != HttpStatus.NOT_FOUND) {
            response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, SecurityErrors.challenge(status, failure));
        }
        String path = PublicRequestPath.sanitize(request.getPath().value(), request.getPath().contextPath().value());
        byte[] bytes = mapper.writeValueAsBytes(SecurityErrors.response(status, path,
                exchange.getRequiredAttribute(HeaderConstants.CORRELATION_ID_HEADER)));
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }
}
