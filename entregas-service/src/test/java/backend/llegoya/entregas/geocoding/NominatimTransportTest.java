package backend.llegoya.entregas.geocoding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Pruebas de transporte HTTP real para NominatimClient (F04 / T40).
 *
 * <p>Verifica timeouts reales de lectura (espera de cabeceras y recepción de cuerpo), rechazo estricto de redirecciones,
 * no propagación de credenciales del contexto y sanitización de mensajes de error.</p>
 */
class NominatimTransportTest {

    private static final DireccionDTO DIRECCION = new DireccionDTO(
            101, "Av. Vélez Sarsfield", 1500, null, null, "Nueva Córdoba",
            "Córdoba", "Córdoba", "X5000", null, null);

    private HttpServer stub;
    private ExecutorService executor;

    @BeforeEach
    void preparar() throws IOException {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        stub.setExecutor(executor);
    }

    @AfterEach
    void cerrar() {
        stub.stop(0);
        executor.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aplicaTimeoutDuranteLaEsperaDeCabecerasYDelCuerpo(boolean enviarCabeceras) {
        var fin = new CountDownLatch(1);
        var alcanzado = new CountDownLatch(1);

        stub.createContext("/search", exchange -> {
            try (exchange) {
                byte[] bytes = "[{\"lat\":\"-31.42\",\"lon\":\"-64.19\"}]".getBytes(StandardCharsets.UTF_8);
                if (enviarCabeceras) {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes, 0, 1);
                    exchange.getResponseBody().flush();
                }
                alcanzado.countDown();
                fin.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        NominatimClient cliente = arrancar(Duration.ofMillis(400));
        try {
            assertTimeout(Duration.ofSeconds(4), () -> assertIndisponible(cliente));
            assertThat(alcanzado.getCount()).isZero();
        } finally {
            fin.countDown();
        }
    }

    @Test
    void noSigueRedireccionNiPropagaCredencialesDelContexto() {
        var redirecciones = new AtomicInteger();
        var credenciales = new AtomicInteger();
        var peticiones = new AtomicInteger();

        stub.createContext("/search", exchange -> {
            peticiones.incrementAndGet();
            for (String nombre : new String[]{"Authorization", "Proxy-Authorization", "Cookie"}) {
                if (exchange.getRequestHeaders().containsKey(nombre)) {
                    credenciales.incrementAndGet();
                }
            }
            exchange.getResponseHeaders().set("Location", "/redireccion-nominatim");
            responder(exchange, 302, "[]");
        });

        stub.createContext("/redireccion-nominatim", exchange -> {
            redirecciones.incrementAndGet();
            responder(exchange, 200, "[{\"lat\":\"-31.42\",\"lon\":\"-64.19\"}]");
        });

        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-secreto-no-filtrar");
        request.addHeader("Proxy-Authorization", "Basic credenciales-secretas");
        request.addHeader("Cookie", "session=secreta");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("local", "sintetica"));

        try {
            assertIndisponible(arrancar(Duration.ofSeconds(2)));
            assertThat(peticiones.get()).isEqualTo(1);
            assertThat(redirecciones.get()).isZero();
            assertThat(credenciales.get()).isZero();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 500, 502, 503})
    void clasificaYSanitizaErroresRemotosYJsonMalformado(int estado) {
        stub.createContext("/search", exchange -> responder(exchange, estado, "{payload-invalido-o-corrupto"));
        assertIndisponible(arrancar(Duration.ofSeconds(2)));
    }

    private NominatimClient arrancar(Duration readTimeout) {
        stub.start();
        var properties = new NominatimProperties(
                true,
                "http://127.0.0.1:" + stub.getAddress().getPort(),
                Duration.ofSeconds(2),
                readTimeout,
                "ar",
                "LlegoYa-test/1.0",
                "es-AR"
        );
        var restClient = new NominatimConfiguration().nominatimRestClient(properties);
        return new NominatimClient(restClient, properties);
    }

    private void assertIndisponible(NominatimClient cliente) {
        assertThatThrownBy(() -> cliente.geocodificar(DIRECCION))
                .isInstanceOfSatisfying(ExternalServiceUnavailableException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error).hasMessage("El servicio de geocodificación no está disponible.");
                    assertThat(error.getMessage()).doesNotContain("Vélez Sarsfield", "token-secreto");
                });
    }

    private void responder(HttpExchange exchange, int estado, String cuerpo) throws IOException {
        try (exchange) {
            byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(estado, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
