package backend.llegoya.commons.security;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.PathContainer;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeycloakJwtIT {
    @Test
    void validatesRealFunctionalAndTechnicalTokensAndSeparatesBothDirections() throws Exception {
        var policy = new JwtPolicy(required("LLEGOYA_OIDC_ISSUER"), null, null, null, null, null, null);
        var decoder = new ServletApiSecurity().jwtDecoder(policy);
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(policy::authorities);
        var operator = converter.convert(decoder.decode(required("T12_REAL_FUNCTIONAL_TOKEN")));
        assertThrows(JwtException.class, () -> decoder.decode(required("T12_REAL_ID_TOKEN")));

        String entregasToken = receiveClientToken(policy, policy.entregasClient(), "LLEGOYA_ENTREGAS_CLIENT_SECRET", true);
        String pedidosToken = receiveClientToken(policy, policy.pedidosClient(), "LLEGOYA_PEDIDOS_CLIENT_SECRET", true);
        var entregas = converter.convert(decoder.decode(entregasToken));
        var pedidos = converter.convert(decoder.decode(pedidosToken));
        assertEquals(1, entregas.getAuthorities().stream().filter(a -> a.getAuthority().startsWith("ROLE_")).count());
        assertEquals(1, pedidos.getAuthorities().stream().filter(a -> a.getAuthority().startsWith("ROLE_")).count());
        assertFalse(operator.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_INTERNAL_SERVICE")));

        var internal = ApiPolicy.direct(ApiPolicy.Service.PEDIDOS, "PATCH",
                PathContainer.parsePath("/pedidos/101/entrega"), false).orElseThrow().access();
        var deposit = ApiPolicy.direct(ApiPolicy.Service.ENTREGAS, "GET",
                PathContainer.parsePath("/depositos/1"), false).orElseThrow().access();
        assertTrue(ApiPolicy.permits(internal, entregas, policy));
        assertFalse(ApiPolicy.permits(internal, pedidos, policy));
        assertFalse(ApiPolicy.permits(internal, operator, policy));
        assertTrue(ApiPolicy.permits(deposit, pedidos, policy));
        assertTrue(ApiPolicy.permits(deposit, operator, policy));
        assertFalse(ApiPolicy.permits(deposit, entregas, policy));
        assertTrue(policy.validator(false).validate(decoder.decode(entregasToken)).hasErrors());
        assertTrue(policy.validator(false).validate(decoder.decode(pedidosToken)).hasErrors());
    }

    @Test
    void renewsRealTokenAsItApproachesExpiry() throws Exception {
        var policy = new JwtPolicy(required("LLEGOYA_OIDC_ISSUER"), null, null, null, null, null, null);
        String received = receiveClientToken(policy, policy.entregasClient(), "LLEGOYA_ENTREGAS_CLIENT_SECRET", false);
        var jwt = new ServletApiSecurity().jwtDecoder(policy).decode(received);
        assertEquals(policy.entregasClient(), jwt.getClaimAsString("azp"));
    }

    private static String receiveClientToken(JwtPolicy policy, String id, String secretVariable,
                                             boolean expectReuse) throws Exception {
        var received = new AtomicReference<String>();
        HttpServer peer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            peer.createContext("/resource", exchange -> {
                try (exchange) {
                    received.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    exchange.sendResponseHeaders(204, -1);
                }
            });
            peer.start();
            var destination = URI.create("http://127.0.0.1:" + peer.getAddress().getPort());
            var endpoint = URI.create(policy.issuer() + "/protocol/openid-connect/token");
            var client = new TechnicalHttpClient(id, required(secretVariable), endpoint, destination).restClient();
            client.get().uri("/resource").retrieve().toBodilessEntity();
            String first = received.getAndSet(null);
            client.get().uri("/resource").retrieve().toBodilessEntity();
            String second = received.get();
            assertTrue(first != null && first.startsWith("Bearer ") && second != null && second.startsWith("Bearer "),
                    "Ambas llamadas requieren un token técnico");
            assertTrue(expectReuse == first.equals(second),
                    expectReuse ? "Se esperaba reutilizar el token vigente" : "Se esperaba renovar el token");
            return second.substring("Bearer ".length());
        } finally {
            peer.stop(0);
        }
    }

    private static String required(String variable) {
        String value = System.getenv(variable);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Falta la variable de prueba " + variable);
        }
        return value;
    }
}
