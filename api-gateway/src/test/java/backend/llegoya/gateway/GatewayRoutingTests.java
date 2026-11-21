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

import com.sun.net.httpserver.HttpServer;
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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Execution(ExecutionMode.SAME_THREAD)
class GatewayRoutingTests {

    private static final Queue<ReceivedRequest> PEDIDOS_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final Queue<ReceivedRequest> ENTREGAS_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final CountDownLatch RELEASE_SLOW_RESPONSE = new CountDownLatch(1);

    private static HttpServer pedidos;
    private static HttpServer entregas;
    private static HttpClient client;

    @LocalServerPort
    private int port;

    @BeforeAll
    static void startDestinations() throws IOException {
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        pedidos = startStub(PEDIDOS_REQUESTS, 201, "pedidos");
        entregas = startStub(ENTREGAS_REQUESTS, 200, "entregas");
    }

    @DynamicPropertySource
    static void destinationUrls(DynamicPropertyRegistry registry) {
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
        "GET, /swagger-ui.html",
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
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl(port) + path))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .method(method, publisher)
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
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
