package backend.llegoya.gateway;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.config.HttpClientProperties;
import org.springframework.cloud.gateway.route.RouteLocator;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiGatewayApplicationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private HttpClientProperties httpClientProperties;

    @Test
    void startsWithNoRoutesAndConfiguredTimeouts() {
        assertThat(routeLocator.getRoutes().collectList().block(Duration.ofSeconds(5))).isEmpty();
        assertThat(httpClientProperties.getConnectTimeout()).isEqualTo(1000);
        assertThat(httpClientProperties.getResponseTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /api/pedidos/prueba",
        "POST, /pedidos",
        "POST, /entregas",
        "GET, /api/entregas/prueba",
        "POST, /api/pedidos/prueba-sin-destino",
        "GET, /v3/api-docs",
        "GET, /swagger-ui.html",
        "GET, /actuator/gateway/routes"
    })
    void defaultConfigurationDoesNotPublishRoutes(String method, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).isEqualTo(404);
        }
    }
}
