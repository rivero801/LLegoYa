package backend.llegoya.gateway;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.sun.net.httpserver.HttpServer;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Execution(ExecutionMode.SAME_THREAD)
class GatewayRoutingTests {

    private static final Queue<ReceivedRequest> PEDIDOS_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final Queue<ReceivedRequest> ENTREGAS_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final CountDownLatch RELEASE_SLOW_RESPONSE = new CountDownLatch(1);

    private static HttpServer pedidos;
    private static HttpServer entregas;
    private static HttpClient client;
    private static HttpServer jwks;
    private static RSAKey signingKey;
    private static RSAKey untrustedKey;
    private static final String ISSUER = "https://issuer.t12.invalid/realms/llegoya";

    @LocalServerPort
    private int port;

    @BeforeAll
    static void startDestinations() throws Exception {
        signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        untrustedKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwks.createContext("/certs", exchange -> {
            try (exchange) {
                byte[] keys = ("{\"keys\":[" + signingKey.toPublicJWK().toJSONString() + "]}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, keys.length);
                exchange.getResponseBody().write(keys);
            }
        });
        jwks.start();
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        pedidos = startStub(PEDIDOS_REQUESTS, 201, "pedidos");
        entregas = startStub(ENTREGAS_REQUESTS, 200, "entregas");
    }

    @DynamicPropertySource
    static void destinationUrls(DynamicPropertyRegistry registry) {
        registry.add("llegoya.security.jwt.issuer", () -> ISSUER);
        registry.add("llegoya.security.jwt.jwk-set-uri", () -> baseUrl(jwks.getAddress().getPort()) + "/certs");
        registry.add("PEDIDOS_BASE_URL", () -> baseUrl(pedidos.getAddress().getPort()));
        registry.add("ENTREGAS_BASE_URL", () -> baseUrl(entregas.getAddress().getPort()));
    }

    @BeforeEach
    void clearRequests() {
        PEDIDOS_REQUESTS.clear();
        ENTREGAS_REQUESTS.clear();
    }

    @AfterAll
    static void stopDestinations() throws IOException {
        RELEASE_SLOW_RESPONSE.countDown();
        if (pedidos != null) {
            pedidos.stop(0);
        }
        if (entregas != null) {
            entregas.stop(0);
        }
        if (jwks != null) {
            jwks.stop(0);
        }
        if (client != null) {
            client.close();
        }
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /pedidos",
        "GET, /pedidos",
        "GET, /pedidos/123",
        "PUT, /pedidos/123",
        "PATCH, /pedidos/123/cancelacion",
        "GET, /pedidos/123/historial-estados",
        "GET, /seguimiento/token-publico"
    })
    void forwardsOnlyToPedidos(String method, String path) throws Exception {
        ReceivedRequest expected = sampleRequest(method, path);

        HttpResponse<String> response = send(method, path + "?" + expected.query(), expected.body());

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).isEqualTo("pedidos");
        assertThat(PEDIDOS_REQUESTS).containsExactly(expected);
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /depositos",
        "GET, /depositos",
        "GET, /depositos/4",
        "PUT, /depositos/4",
        "PATCH, /depositos/4/baja",
        "POST, /vehiculos",
        "GET, /vehiculos",
        "GET, /vehiculos/AE123BC",
        "PUT, /vehiculos/AE123BC",
        "PATCH, /vehiculos/AE123BC/disponibilidad",
        "PATCH, /vehiculos/AE123BC/baja",
        "POST, /entregas",
        "GET, /entregas",
        "GET, /entregas/70",
        "GET, /entregas/70/ruta",
        "PATCH, /entregas/70/inicio",
        "GET, /entregas/70/paradas",
        "GET, /paradas/501",
        "PATCH, /paradas/501/entrega",
        "PATCH, /paradas/501/fallo",
        "PATCH, /entregas/70/cierre"
    })
    void forwardsOnlyToEntregas(String method, String path) throws Exception {
        ReceivedRequest expected = sampleRequest(method, path);

        HttpResponse<String> response = send(method, path + "?" + expected.query(), expected.body());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("entregas");
        assertThat(ENTREGAS_REQUESTS).containsExactly(expected);
        assertThat(PEDIDOS_REQUESTS).isEmpty();
    }

    @Test
    void exposesSwaggerUiAndRoutesServiceOpenApiDocuments() throws Exception {
        HttpResponse<String> ui = send("GET", "/swagger-ui.html", "");
        assertThat(ui.statusCode()).isBetween(200, 399);

        HttpResponse<String> pedidosDoc = send("GET", "/openapi/pedidos", "");
        assertThat(pedidosDoc.statusCode()).isEqualTo(201);
        assertThat(pedidosDoc.body()).isEqualTo("pedidos");
        assertThat(PEDIDOS_REQUESTS).containsExactly(new ReceivedRequest("GET", "/v3/api-docs", null, ""));

        HttpResponse<String> entregasDoc = send("GET", "/openapi/entregas", "");
        assertThat(entregasDoc.statusCode()).isEqualTo(200);
        assertThat(entregasDoc.body()).isEqualTo("entregas");
        assertThat(ENTREGAS_REQUESTS).containsExactly(new ReceivedRequest("GET", "/v3/api-docs", null, ""));
    }

    @ParameterizedTest
    @CsvSource({
        "PATCH, /pedidos/123/inicio-ruta",
        "PATCH, /pedidos/123/entrega",
        "PATCH, /pedidos/123/intento-fallido",
        "GET, '/pedidos?ids=101,102'",
        "GET, /pedidos?ids=",
        "GET, /pedidos?ids",
        "GET, /pedidos?pagina=2&ids=101&ids=102",
        "GET, /pedidos?%69ds=101",
        "GET, /inexistente",
        "POST, /api/pedidos",
        "POST, /api/entregas",
        "POST, /api/pedidos/prueba",
        "GET, /api/entregas/prueba",
        "POST, /api/pedidos/prueba-sin-destino",
        "POST, /pedidos/123",
        "POST, /pedidos/",
        "GET, /pedidos/123/historial-estados/interno",
        "DELETE, /pedidos/123",
        "GET, /entregas/70/inicio",
        "PATCH, /entregas/70/paradas",
        "GET, /depositos/4/interno",
        "POST, /api/pedidos-interno/prueba",
        "GET, /v3/api-docs",
        "GET, /actuator/gateway/routes",
        "GET, /pedidos/v3/api-docs",
        "GET, /entregas/swagger-ui/index.html",
        "GET, /entregas/actuator/health"
    })
    void rejectsUnlistedRequestsWithoutForwarding(String method, String path) throws Exception {
        assertThat(send(method, path, "").statusCode()).isEqualTo(404);
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    private static ReceivedRequest sampleRequest(String method, String path) {
        String query = "filtro=a%20b&tag=uno&tag=dos";
        String body = method.equals("GET") ? "" : """
                {"mensaje":"envío de prueba"}
                """;
        return new ReceivedRequest(method, path, query, body);
    }

    @Test
    void returnsGatewayTimeoutWhenDestinationDoesNotRespond() throws Exception {
        try {
            HttpResponse<String> response = send("POST", "/pedidos?delay=true", "");

            assertThat(response.statusCode()).isEqualTo(504);
            assertThat(PEDIDOS_REQUESTS).containsExactly(new ReceivedRequest("POST", "/pedidos", "delay=true", ""));
            assertThat(ENTREGAS_REQUESTS).isEmpty();
        } finally {
            RELEASE_SLOW_RESPONSE.countDown();
        }
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.BodyPublisher publisher = body.isEmpty()
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body);
        var request = HttpRequest.newBuilder(URI.create(baseUrl(port) + path))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .method(method, publisher);
        if (!path.startsWith("/seguimiento/")) {
            String role = (method.equals("PATCH") && (path.contains("/inicio") || path.startsWith("/paradas/")))
                    && !path.startsWith("/pedidos") ? "REPARTIDOR" : "OPERADOR_LOGISTICO";
            request.header("Authorization", "Bearer " + signed("llegoya-api", "llegoya-web", List.of(role)));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rejectsUnauthenticatedAndWrongRolesWithCorrelatedJson() throws Exception {
        var web = webClient();
        web.get().uri("/pedidos").header("X-Correlation-Id", "missing-t12")
                .exchange().expectStatus().isUnauthorized().expectHeader().valueEquals("WWW-Authenticate", "Bearer")
                .expectHeader().valueEquals("X-Correlation-Id", "missing-t12")
                .expectBody().jsonPath("$.code").isEqualTo("NO_AUTENTICADO")
                .jsonPath("$.correlationId").isEqualTo("missing-t12");
        web.patch().uri("/paradas/1/entrega")
                .header("Authorization", "Bearer " + signed("llegoya-api", "llegoya-web", List.of("ADMINISTRADOR")))
                .exchange().expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("ACCESO_DENEGADO");
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();

        web.patch().uri("/paradas/1/entrega")
                .header("Authorization", "Bearer " + signed("llegoya-api", "llegoya-web", List.of("OPERADOR_LOGISTICO")))
                .exchange().expectStatus().isOk().expectBody(String.class).isEqualTo("entregas");
        assertThat(ENTREGAS_REQUESTS).hasSize(1);
    }

    @Test
    void catalogRejectionPrecedesBearerProcessingAndRedactsTracking() {
        var web = webClient();
        web.get().uri("/pedidos?ids=1").header("Authorization", "Bearer malformed")
                .header("X-Correlation-Id", "hidden-t12").exchange().expectStatus().isNotFound()
                .expectHeader().valueEquals("X-Correlation-Id", "hidden-t12")
                .expectBody().jsonPath("$.path").isEqualTo("/pedidos")
                .jsonPath("$.correlationId").isEqualTo("hidden-t12");
        web.post().uri("/seguimiento/token-privado").exchange().expectStatus().isNotFound()
                .expectBody().jsonPath("$.path").isEqualTo("/seguimiento/{token}");
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @Test
    void rejectsAmbiguousBearerWithoutReflectingSecrets() throws Exception {
        String valid = signed("llegoya-api", "llegoya-web", List.of("OPERADOR_LOGISTICO"));
        webClient().get().uri("/pedidos?access_token=secret-value")
                .header("Authorization", "Bearer " + valid)
                .exchange().expectStatus().isBadRequest()
                .expectHeader().valueEquals("WWW-Authenticate", "Bearer error=\"invalid_request\"")
                .expectBody().jsonPath("$.path").isEqualTo("/pedidos");
        webClient().get().uri("/pedidos").header("Authorization", "Bearer first", "Bearer second")
                .exchange().expectStatus().isBadRequest();
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"malformed", "signature", "expired", "future", "issuer", "audience",
            "exp", "azp", "unexpected-client", "type", "id", "technical", "mixed"})
    void validatesRealSignatureAndAccessTokenClaims(String invalid) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().subject("t12").issueTime(Date.from(now))
                .issuer(invalid.equals("issuer") ? ISSUER + "-other" : ISSUER)
                .audience(switch (invalid) {
                    case "audience" -> List.of("foreign");
                    case "technical" -> List.of("llegoya-api-interna");
                    case "mixed" -> List.of("llegoya-api", "llegoya-api-interna");
                    default -> List.of("llegoya-api");
                })
                .claim("realm_access", Map.of("roles", List.of("OPERADOR_LOGISTICO", "INTERNAL_SERVICE")));
        if (!invalid.equals("exp")) {
            claims.expirationTime(Date.from(invalid.equals("expired") ? now.minusSeconds(300) : now.plusSeconds(300)));
        }
        if (invalid.equals("future")) {
            claims.notBeforeTime(Date.from(now.plusSeconds(300)));
        }
        if (!invalid.equals("azp")) {
            claims.claim("azp", switch (invalid) {
                case "technical" -> "llegoya-interno";
                case "unexpected-client" -> "otro-cliente";
                default -> "llegoya-web";
            });
        }
        if (!invalid.equals("type")) {
            claims.claim("typ", invalid.equals("id") ? "ID" : "Bearer");
        }
        String token = invalid.equals("malformed") ? "invalid" :
                sign(claims.build(), invalid.equals("signature") ? untrustedKey : signingKey);
        webClient().get().uri("/pedidos").headers(headers -> headers.setBearerAuth(token)).exchange()
                .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("NO_AUTENTICADO");
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @Test
    void forwardsCorrelationToDestinationAndReturnsItOnce() {
        webClient().get().uri("/seguimiento/token-publico").header("X-Correlation-Id", "public-t12")
                .exchange().expectStatus().isCreated()
                .expectHeader().values("X-Correlation-Id", values ->
                        assertThat(values).containsExactly("public-t12"))
                .expectHeader().valueEquals("X-Upstream-Correlation", "public-t12");
        assertThat(PEDIDOS_REQUESTS).hasSize(1);
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @Test
    void concurrentRejectedRequestsKeepTheirOwnCorrelation() {
        java.util.stream.IntStream.range(0, 12).parallel().forEach(index -> {
            String correlation = "trace-" + index;
            webClient().get().uri("/pedidos").header("X-Correlation-Id", correlation)
                    .exchange().expectStatus().isUnauthorized().expectHeader()
                    .valueEquals("X-Correlation-Id", correlation).expectBody()
                    .jsonPath("$.correlationId").isEqualTo(correlation);
        });
        webClient().get().uri("/pedidos").exchange().expectStatus().isUnauthorized()
                .expectHeader().valueMatches("X-Correlation-Id", "[0-9a-f-]{36}");
    }

    private WebTestClient webClient() {
        return WebTestClient.bindToServer().baseUrl(baseUrl(port)).build();
    }

    private static String signed(String audience, String clientId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject("t12")
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300)))
                .audience(audience).claim("typ", "Bearer").claim("azp", clientId)
                .claim("realm_access", Map.of("roles", roles)).build();
        return sign(claims, signingKey);
    }

    private static String sign(JWTClaimsSet claims, RSAKey key) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static HttpServer startStub(Queue<ReceivedRequest> requests, int status, String body)
            throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] response = body.getBytes(StandardCharsets.UTF_8);

        // Capture any forwarded request so a downstream 404 cannot mask an accidental route.
        server.createContext("/", exchange -> {
            try (exchange) {
                URI uri = exchange.getRequestURI();
                String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                requests.add(new ReceivedRequest(exchange.getRequestMethod(), uri.getRawPath(), uri.getRawQuery(),
                        requestBody));

                if ("delay=true".equals(uri.getRawQuery())) {
                    try {
                        RELEASE_SLOW_RESPONSE.await(15, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
                String correlation = exchange.getRequestHeaders().getFirst("X-Correlation-Id");
                if (correlation != null) {
                    exchange.getResponseHeaders().set("X-Correlation-Id", correlation);
                    exchange.getResponseHeaders().set("X-Upstream-Correlation", correlation);
                }
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        return server;
    }

    private static String baseUrl(int port) {
        return "http://127.0.0.1:" + port;
    }

    private record ReceivedRequest(String method, String path, String query, String body) {
    }
}
