package backend.llegoya.gateway;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.reactor.netty.NettyWebServer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.reactive.context.ReactiveWebServerApplicationContext;
import org.springframework.cloud.gateway.config.HttpClientProperties;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.ClassUtils;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.HeaderConstants;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiGatewayApplicationTests {

    private static Socket unavailableDestination;

    @LocalServerPort
    private int port;

    @Autowired
    private ReactiveWebServerApplicationContext context;

    @Autowired
    private HttpClientProperties httpClientProperties;

    @BeforeAll
    static void reserveUnavailableDestination() throws IOException {
        unavailableDestination = new Socket();
        // A bound socket that is not listening reserves the port and refuses connections.
        unavailableDestination.bind(new InetSocketAddress("127.0.0.1", 0));
    }

    @DynamicPropertySource
    static void destinationUrl(DynamicPropertyRegistry registry) {
        registry.add("PEDIDOS_BASE_URL", () -> "http://127.0.0.1:" + unavailableDestination.getLocalPort());
    }

    @AfterAll
    static void releaseUnavailableDestination() throws IOException {
        if (unavailableDestination != null) {
            unavailableDestination.close();
        }
    }

    @Test
    void startsOnNettyWithoutSpringMvcAndKeepsConfiguredTimeouts() {
        assertThat(context.getWebServer()).isInstanceOf(NettyWebServer.class);
        assertThat(ClassUtils.isPresent("org.springframework.web.servlet.DispatcherServlet", context.getClassLoader()))
                .isFalse();
        assertThat(httpClientProperties.getConnectTimeout()).isEqualTo(1000);
        assertThat(httpClientProperties.getResponseTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void returnsServerErrorWhenConfiguredDestinationRefusesConnection() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/pedidos"))
                .timeout(Duration.ofSeconds(12))
                .build();

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).isBetween(500, 599);
        }
    }

    @Test
    void contextLoadsYTiposDeCommonsDisponibles() {
        ErrorResponseDTO error = ErrorResponseDTO.of(
                401,
                "Unauthorized",
                "NO_AUTENTICADO",
                "Token ausente",
                "/pedidos",
                "corr-gw-1"
        );
        org.assertj.core.api.Assertions.assertThat(HeaderConstants.CORRELATION_ID_HEADER)
                .isEqualTo("X-Correlation-Id");
        org.assertj.core.api.Assertions.assertThat(error.status()).isEqualTo(401);
    }
}
