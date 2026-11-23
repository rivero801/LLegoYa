package backend.llegoya.commons.security;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.util.CorrelationIdContext;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TechnicalHttpClientTests {
    private final AtomicInteger authorizations = new AtomicInteger();
    private final AtomicInteger foreignRequests = new AtomicInteger();
    private final List<Call> calls = new ArrayList<>();
    private HttpServer local;
    private HttpServer foreign;
    private int expiresIn = 300;

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1", "http://127.0.0.1:1", "https://127.0.0.1:65535"})
    void acceptsImplicitAndValidPorts(String endpoint) {
        var uri = URI.create(endpoint);
        assertThat(new TechnicalHttpClient("test-client", "", uri, uri).restClient()).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:0", "http://127.0.0.1:65536", "http://127.0.0.1:-1",
            "http://127.0.0.1:abc", "http://127.0.0.1:", "ftp://127.0.0.1",
            "http://synthetic@127.0.0.1", "http://127.0.0.1?x=1", "http://127.0.0.1#fragment"})
    void rejectsInvalidEndpointsForBothDestinations(String endpoint) {
        var invalid = URI.create(endpoint);
        var valid = URI.create("http://127.0.0.1");
        assertThatThrownBy(() -> new TechnicalHttpClient("test-client", "", valid, invalid))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Configuración de URI técnica inválida");
        assertThatThrownBy(() -> new TechnicalHttpClient("test-client", "", invalid, valid))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Configuración de URI técnica inválida");
    }

    @BeforeEach
    void setup() throws IOException {
        foreign = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        foreign.createContext("/", exchange -> {
            foreignRequests.incrementAndGet();
            exchange.close();
        });
        foreign.start();

        local = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        local.createContext("/token", exchange -> {
            try (exchange) {
                int number = authorizations.incrementAndGet();
                if (!"Basic dGVzdC1jbGllbnQ6dGVzdC1zZWNyZXQ=".equals(exchange.getRequestHeaders()
                        .getFirst(HttpHeaders.AUTHORIZATION))
                        || !"grant_type=client_credentials".equals(new String(exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.UTF_8))) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                byte[] body = ("{\"access_token\":\"test-" + number
                        + "\",\"token_type\":\"Bearer\",\"expires_in\":" + expiresIn + "}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        local.createContext("/peer", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                synchronized (calls) {
                    calls.add(new Call(headers.getFirst("Authorization"), headers.getFirst("X-Correlation-Id"),
                            headers.getFirst("X-Idempotency-Key")));
                }
                exchange.sendResponseHeaders(204, -1);
            }
        });
        local.createContext("/redirect", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", origin(foreign) + "/other");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        local.start();
    }

    @AfterEach
    void cleanup() {
        CorrelationIdContext.clear();
        local.stop(0);
        foreign.stop(0);
    }

    @Test
    void reusesValidTokenAndKeepsExplicitRequestCorrelationAndIdempotency() {
        var client = client("/token");
        CorrelationIdContext.set("correlation-a");
        client.patch().uri("/peer").header("X-Idempotency-Key", "command-a").retrieve().toBodilessEntity();
        CorrelationIdContext.set("correlation-b");
        client.get().uri("/peer").retrieve().toBodilessEntity();

        assertThat(authorizations.get()).isEqualTo(1);
        assertThat(calls).containsExactly(new Call("Bearer test-1", "correlation-a", "command-a"),
                new Call("Bearer test-1", "correlation-b", null));
    }

    @Test
    void renewsWhenTheTokenFallsWithinTheExpiryWindow() {
        expiresIn = 1;
        var client = client("/token");
        client.get().uri("/peer").retrieve().toBodilessEntity();
        client.get().uri("/peer").retrieve().toBodilessEntity();
        assertThat(authorizations.get()).isEqualTo(2);
        assertThat(calls).extracting(Call::authorization).containsExactly("Bearer test-1", "Bearer test-2");
    }

    @Test
    void originAndRedirectsCannotCarryCredentialsToAnotherService() {
        var client = client("/token");
        assertThatThrownBy(() -> client.get().uri(origin(foreign) + "/other").retrieve().toBodilessEntity())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(authorizations.get()).isZero();
        assertThat(client.get().uri("/redirect").retrieve().toBodilessEntity().getStatusCode().value())
                .isEqualTo(302);
        assertThat(foreignRequests.get()).isZero();
    }

    @Test
    void tokenEndpointFailureStopsRequestAndExposesOnlyPublicError() {
        assertThatThrownBy(() -> client("/missing-token").get().uri("/peer").retrieve().toBodilessEntity())
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessage("No se pudo obtener la autorización técnica.")
                .hasNoCause();
        assertThat(calls).isEmpty();
    }

    @Test
    void rejectsInvalidExplicitPorts() {
        assertThatThrownBy(() -> new TechnicalHttpClient("test-client", "test-secret",
                URI.create("http://127.0.0.1:0/token"), URI.create(origin(local))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TechnicalHttpClient("test-client", "test-secret",
                URI.create(origin(local) + "/token"), URI.create("http://127.0.0.1:65536")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private org.springframework.web.client.RestClient client(String tokenPath) {
        return new TechnicalHttpClient("test-client", "test-secret",
                URI.create(origin(local) + tokenPath), URI.create(origin(local))).restClient();
    }

    private static String origin(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private record Call(String authorization, String correlation, String idempotency) {}
}
