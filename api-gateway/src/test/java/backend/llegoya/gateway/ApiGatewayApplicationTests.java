package backend.llegoya.gateway;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.reactor.netty.NettyWebServer;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Mono;

import static org.mockito.Mockito.when;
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

    @MockitoBean
    private ReactiveJwtDecoder decoder;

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
        Instant now = Instant.now();
        var jwt = Jwt.withTokenValue("routing-test").subject("operator").header("alg", "RS256")
                .issuedAt(now).expiresAt(now.plusSeconds(300))
                .audience(List.of("llegoya-api")).claim("azp", "llegoya-web")
                .claim("realm_access", Map.of("roles", List.of("OPERADOR_LOGISTICO"))).build();
        when(decoder.decode("routing-test")).thenReturn(Mono.just(jwt));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/pedidos"))
                .header("Authorization", "Bearer routing-test")
                .timeout(Duration.ofSeconds(12))
                .build();

        try (HttpClient client = HttpClient.newHttpClient()) {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.body()).contains("\"status\":503", "\"code\":\"SERVICIO_REMOTO_NO_DISPONIBLE\"")
                    .doesNotContain("ConnectException", "stackTrace");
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
