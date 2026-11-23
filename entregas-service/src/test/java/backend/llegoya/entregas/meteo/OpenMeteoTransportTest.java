package backend.llegoya.entregas.meteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import backend.llegoya.entregas.service.ClimaService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class OpenMeteoTransportTest {
    private static final Coordenadas PUNTO = new Coordenadas(-31.4, -64.18);
    private static final Clock RELOJ = Clock.fixed(Instant.parse("2026-11-23T09:11:00Z"), ZoneOffset.UTC);
    private static final Duration VIAJE = Duration.ofHours(1);
    private static final String UNIDADES = """
            "hourly_units":{"time":"unixtime","precipitation":"mm","wind_gusts_10m":"km/h",
                            "visibility":"m","weather_code":"wmo code"},
            """;
    private static final String RESPUESTA = "{" + UNIDADES + """
             "hourly":{"time":[1795424400,1795428000,1795431600],"precipitation":[0,0,0],
                       "wind_gusts_10m":[10,10,10],"visibility":[1000,1000,1000],"weather_code":[97,97,99]}}
            """;
    private static final String RESPUESTA_CORTA = "{" + UNIDADES + """
             "hourly":{"time":[1795424400,1795428000],"precipitation":[0,0],
                       "wind_gusts_10m":[10,10],"visibility":[1000,1000],"weather_code":[97,97]}}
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

    @Test
    void usaLaVentanaUtcYEvaluaElAgregadoFinalYLaInstantaneaAdyacente() {
        var consulta = new AtomicReference<String>();
        stub.createContext("/v1/forecast", exchange -> {
            consulta.set(exchange.getRequestURI().getQuery());
            responder(exchange, 200, RESPUESTA.replace("\"precipitation\":[0,0,0]", "\"precipitation\":[40,0,25]"));
        });
        ClimaService servicio = arrancar(Duration.ofSeconds(3));

        assertThatThrownBy(() -> servicio.verificarApto(PUNTO, VIAJE))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("25.0 mm/h", "hora meteorológica que termina",
                            "granizo en la muestra horaria adyacente", "2026-11-23T11:00:00Z").doesNotContain("40.0 mm/h");
                });
        assertThat(consulta.get()).contains("start_hour=2026-11-23T09:00", "end_hour=2026-11-23T11:00", "timezone=GMT")
                .doesNotContain("forecast_hours");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            precipitation | [0,0]       | [0,25]       | 422 | 25.0 mm/h
            wind_gusts_10m | [10,10]     | [10,75]      | 422 | 75.0 km/h
            weather_code   | [97,97]     | [96,97]      | 422 | granizo en la muestra horaria adyacente
            weather_code   | [97,97]     | [97,99]      | 422 | granizo en la muestra horaria adyacente
            visibility     | [1000,1000] | [100,1000]   | 422 | Visibilidad de 100.0 m en la muestra horaria adyacente
            visibility     | [1000,1000] | [1000,100]   | 422 | Visibilidad de 100.0 m en la muestra horaria adyacente
            time           | [1795424400,1795428000] | [1795428000] | 503 | incompleta
            weather_code   | [97,97]     | [96,95.9]    | 503 | inválidos
            """)
    void clasificaElRecorrido0911A0940(String campo, String normal, String variante, int estado, String mensaje) {
        String pronostico = RESPUESTA_CORTA
                .replace("\"" + campo + "\":" + normal, "\"" + campo + "\":" + variante);
        var consulta = new AtomicReference<String>();
        stub.createContext("/v1/forecast", exchange -> {
            consulta.set(exchange.getRequestURI().getQuery());
            responder(exchange, 200, pronostico);
        });
        ClimaService servicio = arrancar(Duration.ofSeconds(3));

        assertThatThrownBy(() -> servicio.verificarApto(PUNTO, Duration.ofMinutes(29)))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus().value()).isEqualTo(estado);
                    assertThat(error.getCode()).isEqualTo(estado == 422
                            ? ErrorCodes.CLIMA_ADVERSO : ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error.getMessage()).contains(mensaje);
                });
        assertThat(consulta.get()).contains("start_hour=2026-11-23T09:00", "end_hour=2026-11-23T10:00");
    }

    @Test
    void noSigueRedireccionNiPropagaCredencialesDelContexto() {
        var redirecciones = new AtomicInteger();
        var credenciales = new AtomicInteger();
        var peticiones = new AtomicInteger();
        stub.createContext("/v1/forecast", exchange -> {
            peticiones.incrementAndGet();
            for (String nombre : new String[]{"Authorization", "Proxy-Authorization", "Cookie"}) {
                if (exchange.getRequestHeaders().containsKey(nombre)) {
                    credenciales.incrementAndGet();
                }
            }
            exchange.getResponseHeaders().set("Location", "/redireccion");
            responder(exchange, 302, RESPUESTA);
        });
        stub.createContext("/redireccion", exchange -> {
            redirecciones.incrementAndGet();
            responder(exchange, 200, RESPUESTA);
        });
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer sintético");
        request.addHeader("Proxy-Authorization", "Basic sintetico");
        request.addHeader("Cookie", "sesion=sintetica");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("local", "sintetica"));
        try {
            assertIndisponible(arrancar(Duration.ofSeconds(3)));
            assertThat(peticiones.get()).isEqualTo(1);
            assertThat(redirecciones.get()).isZero();
            assertThat(credenciales.get()).isZero();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 400, 500})
    void clasificaYSanitizaErroresRemotosYJsonMalformado(int estado) {
        stub.createContext("/v1/forecast", exchange -> responder(exchange, estado, "{marcador-remoto"));
        assertIndisponible(arrancar(Duration.ofSeconds(3)));
    }

    @Test
    void rechazaUnCampoDuplicadoEnLaRespuesta() {
        stub.createContext("/v1/forecast", exchange -> responder(exchange, 200,
                RESPUESTA.replace("\"weather_code\":[97,97,99]", "\"weather_code\":[96,97,99],\"weather_code\":[97,97,99]")));
        assertIndisponible(arrancar(Duration.ofSeconds(3)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aplicaTimeoutDuranteLaEsperaDeCabecerasYDelCuerpo(boolean enviarCabeceras) {
        var fin = new CountDownLatch(1);
        var alcanzado = new CountDownLatch(1);
        stub.createContext("/v1/forecast", exchange -> {
            try (exchange) {
                byte[] bytes = RESPUESTA.getBytes(StandardCharsets.UTF_8);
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
        ClimaService servicio = arrancar(Duration.ofMillis(400));
        try {
            assertTimeout(Duration.ofSeconds(4), () -> assertIndisponible(servicio));
            assertThat(alcanzado.getCount()).isZero();
        } finally {
            fin.countDown();
        }
    }

    private ClimaService arrancar(Duration readTimeout) {
        stub.start();
        var properties = new OpenMeteoProperties("http://127.0.0.1:" + stub.getAddress().getPort(),
                Duration.ofSeconds(2), readTimeout);
        var restClient = new OpenMeteoConfiguration().openMeteoRestClient(properties);
        return new ClimaService(new OpenMeteoClient(restClient, RELOJ), new ReglasClima());
    }

    private void assertIndisponible(ClimaService servicio) {
        assertThatThrownBy(() -> servicio.verificarApto(PUNTO, VIAJE))
                .isInstanceOfSatisfying(ExternalServiceUnavailableException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error).hasMessage("El servicio de clima no está disponible.").hasNoCause();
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
