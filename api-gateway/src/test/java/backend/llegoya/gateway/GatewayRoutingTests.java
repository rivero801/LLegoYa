package backend.llegoya.gateway;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("routing-test")
@Execution(ExecutionMode.SAME_THREAD)
class GatewayRoutingTests {

    private static final String PEDIDOS_PATH = "/api/pedidos/prueba";
    private static final String ENTREGAS_PATH = "/api/entregas/prueba";

    private static final Queue<ReceivedRequest> PEDIDOS_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final Queue<ReceivedRequest> ENTREGAS_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final CountDownLatch RELEASE_SLOW_RESPONSE = new CountDownLatch(1);

    private static HttpServer pedidos;
    private static HttpServer entregas;
    private static Socket unavailableDestination;
    private static HttpClient client;

    @LocalServerPort
    private int port;

    @BeforeAll
    static void startDestinations() throws IOException {
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        unavailableDestination = new Socket();
        // Reserve a port without listening so that the connection is refused.
        unavailableDestination.bind(new InetSocketAddress("127.0.0.1", 0));
        pedidos = startStub(PEDIDOS_REQUESTS, 201, "pedidos");
        entregas = startStub(ENTREGAS_REQUESTS, 200, "entregas");
    }

    @DynamicPropertySource
    static void destinationUrls(DynamicPropertyRegistry registry) {
        registry.add("PEDIDOS_BASE_URL", () -> baseUrl(pedidos.getAddress().getPort()));
        registry.add("ENTREGAS_BASE_URL", () -> baseUrl(entregas.getAddress().getPort()));
        registry.add("test.unavailable-base-url", () -> baseUrl(unavailableDestination.getLocalPort()));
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
        if (unavailableDestination != null) {
            unavailableDestination.close();
        }
        if (client != null) {
            client.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {PEDIDOS_PATH, "/pedidos"})
    void forwardsPedidosMethodPathQueryAndBodyOnlyToPedidos(String path) throws Exception {
        String query = "filtro=a%20b&tag=uno&tag=dos";
        String body = """
                {"mensaje":"envío de prueba"}
                """;

        HttpResponse<String> response = send("POST", path + "?" + query, body);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).isEqualTo("pedidos");
        assertThat(PEDIDOS_REQUESTS).containsExactly(new ReceivedRequest("POST", path, query, body));
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"GET, " + ENTREGAS_PATH, "POST, /entregas"})
    void forwardsEntregasOnlyToEntregas(String method, String path) throws Exception {
        HttpResponse<String> response = send(method, path + "?pagina=2", "");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("entregas");
        assertThat(ENTREGAS_REQUESTS).containsExactly(new ReceivedRequest(method, path, "pagina=2", ""));
        assertThat(PEDIDOS_REQUESTS).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "GET, /inexistente",
        "POST, /api/pedidos/inexistente",
        "PATCH, /pedidos/123/inicio-ruta",
        "PATCH, /pedidos/123/entrega",
        "PATCH, /pedidos/123/intento-fallido",
        "GET, /api/pedidos/prueba",
        "POST, /api/entregas/prueba",
        "POST, /api/pedidos/prueba/",
        "POST, /api/pedidos/prueba/interno",
        "GET, /api/entregas/interno",
        "POST, /api/pedidos-interno/prueba",
        "GET, /v3/api-docs",
        "GET, /swagger-ui.html",
        "GET, /actuator/gateway/routes",
        "POST, /api/pedidos/v3/api-docs",
        "GET, /api/entregas/swagger-ui/index.html",
        "GET, /api/entregas/actuator/health"
    })
    void rejectsUnlistedRequestsWithoutForwarding(String method, String path) throws Exception {
        assertThat(send(method, path, "").statusCode()).isEqualTo(404);
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();
    }

    @Test
    void returnsServerErrorWhenDestinationRefusesConnection() throws Exception {
        HttpResponse<String> response = send("POST", "/api/pedidos/prueba-sin-destino", "");

        assertThat(response.statusCode()).isBetween(500, 599);
        assertThat(PEDIDOS_REQUESTS).isEmpty();
        assertThat(ENTREGAS_REQUESTS).isEmpty();
        assertThat(send("GET", ENTREGAS_PATH, "").body()).isEqualTo("entregas");
    }

    @Test
    void returnsGatewayTimeoutWhenDestinationDoesNotRespond() throws Exception {
        try {
            HttpResponse<String> response = send("POST", PEDIDOS_PATH + "?delay=true", "");

            assertThat(response.statusCode()).isEqualTo(504);
            assertThat(PEDIDOS_REQUESTS).containsExactly(new ReceivedRequest("POST", PEDIDOS_PATH, "delay=true", ""));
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
