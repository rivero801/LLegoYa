package backend.llegoya.entregas.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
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
 * Pruebas de transporte HTTP real para OsrmClient (F04 / T40).
 *
 * <p>Verifica timeouts reales de lectura (espera de cabeceras y recepción de cuerpo), rechazo de redirecciones,
 * no propagación de cabeceras de autenticación y sanitización de mensajes de error.</p>
 */
class OsrmTransportTest {

    private static final PuntoRuta ORIGEN = new PuntoRuta(-31.4125, -64.1982);
    private static final List<PuntoRuta> DESTINOS = List.of(
            new PuntoRuta(-31.3662, -64.2345),
            new PuntoRuta(-31.4201, -64.1888)
    );

    private static final String RESPUESTA_VALIDA = """
            {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2,
             "legs":[{"distance":6000.0,"duration":700.0},{"distance":6500.5,"duration":730.2}]}],
             "waypoints":[{"waypoint_index":0},{"waypoint_index":2},{"waypoint_index":1}]}
            """;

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

        stub.createContext("/trip/v1/driving/", exchange -> {
            try (exchange) {
                byte[] bytes = RESPUESTA_VALIDA.getBytes(StandardCharsets.UTF_8);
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

        OsrmClient cliente = arrancar(Duration.ofMillis(400));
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

        stub.createContext("/trip/v1/driving/", exchange -> {
            peticiones.incrementAndGet();
            for (String nombre : new String[]{"Authorization", "Proxy-Authorization", "Cookie"}) {
                if (exchange.getRequestHeaders().containsKey(nombre)) {
                    credenciales.incrementAndGet();
                }
            }
            exchange.getResponseHeaders().set("Location", "/redireccion-osrm");
            responder(exchange, 302, "{}");
        });

        stub.createContext("/redireccion-osrm", exchange -> {
            redirecciones.incrementAndGet();
            responder(exchange, 200, RESPUESTA_VALIDA);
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
    @ValueSource(ints = {200, 400, 500, 503})
    void clasificaYSanitizaErroresRemotosYJsonMalformado(int estado) {
        stub.createContext("/trip/v1/driving/", exchange -> responder(exchange, estado, "{payload-invalido"));
        assertIndisponible(arrancar(Duration.ofSeconds(2)));
    }

    private OsrmClient arrancar(Duration readTimeout) {
        stub.start();
        var properties = new OsrmProperties(
                "http://127.0.0.1:" + stub.getAddress().getPort(),
                Duration.ofSeconds(2),
                readTimeout
        );
        var restClient = new OsrmConfiguration().osrmRestClient(properties);
        return new OsrmClient(restClient);
    }

    private void assertIndisponible(OsrmClient cliente) {
        assertThatThrownBy(() -> cliente.calcularRuta(ORIGEN, DESTINOS))
                .isInstanceOfSatisfying(ExternalServiceUnavailableException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error).hasMessage("El servicio de rutas no está disponible.");
                    assertThat(error.getMessage()).doesNotContain("-31.4125", "-64.1982", "token-secreto");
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
