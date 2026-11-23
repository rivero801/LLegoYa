package backend.llegoya.entregas.meteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OpenMeteoClientTest {
    private MockRestServiceServer server;
    private OpenMeteoClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://open-meteo.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OpenMeteoClient(builder.build());
    }

    @Test
    void consultaPronosticoConParametrosReproducibles() {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("latitude", "-31.4125"))
                .andExpect(queryParam("longitude", "-64.1982"))
                .andExpect(queryParam("hourly", "precipitation,wind_gusts_10m,visibility,weather_code"))
                .andExpect(queryParam("forecast_hours", "2"))
                .andExpect(queryParam("timeformat", "unixtime"))
                .andExpect(queryParam("wind_speed_unit", "kmh"))
                .andExpect(queryParam("precipitation_unit", "mm"))
                .andRespond(withSuccess("""
                        {"hourly":{"time":[1795402800,1795406400],
                         "precipitation":[0.0,21.5],
                         "wind_gusts_10m":[12.0,75.0],
                         "visibility":[10000.0,150.0],
                         "weather_code":[3,96]}}
                        """, MediaType.APPLICATION_JSON));

        var pronostico = client.consultar(coordenadas(), Duration.ofMinutes(30));

        assertThat(pronostico.horas()).containsExactly(
                new HoraClima(Instant.ofEpochSecond(1795402800L), 0.0, 12.0, 10000.0, 3),
                new HoraClima(Instant.ofEpochSecond(1795406400L), 21.5, 75.0, 150.0, 96));
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({
            "PT30M, 2",
            "PT1H, 2",
            "PT1H1S, 3",
            "PT2H, 3"
    })
    void calculaHorasDeConsultaSegunLaVentana(String duracion, int horas) {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andExpect(queryParam("forecast_hours", String.valueOf(horas)))
                .andRespond(withSuccess(respuestaValida(horas), MediaType.APPLICATION_JSON));

        client.consultar(coordenadas(), Duration.parse(duracion));

        server.verify();
    }

    @Test
    void rechazaEntradaInvalidaSinLlamarAlProveedor() {
        assertThatThrownBy(() -> client.consultar(null, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coordenadas");
        assertThatThrownBy(() -> client.consultar(coordenadas(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ventana");
        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ventana");
        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ventana");
        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ofDays(16).plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("16 días");
        server.verify();
    }

    @Test
    void rechazaCuerpoNuloComoRespuestaIncompleta() {
        responder("null");

        assertRespuestaIncompleta();
    }

    @Test
    void rechazaHourlyAusenteOConArraysFaltantes() {
        responder("{}");

        assertRespuestaIncompleta();

        setUp();
        responder("{\"hourly\":{\"time\":[1795402800,1795406400]}}");

        assertRespuestaIncompleta();
    }

    @Test
    void rechazaArraysConCantidadesDistintas() {
        responder("""
                {"hourly":{"time":[1795402800,1795406400],
                 "precipitation":[0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[3,3]}}
                """);

        assertRespuestaIncompleta();
    }

    @Test
    void rechazaCantidadDeHorasDistintaALaSolicitada() {
        responder(respuestaValida(1));

        assertRespuestaIncompleta();
    }

    @Test
    void rechazaArreglosVacios() {
        responder("""
                {"hourly":{"time":[],"precipitation":[],"wind_gusts_10m":[],
                 "visibility":[],"weather_code":[]}}
                """);

        assertRespuestaIncompleta();
    }

    @Test
    void rechazaValoresNulos() {
        responder("""
                {"hourly":{"time":[1795402800,1795406400],
                 "precipitation":[null,0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[3,3]}}
                """);

        assertValoresInvalidos();
    }

    @Test
    void rechazaValoresNegativos() {
        responder("""
                {"hourly":{"time":[1795402800,1795406400],
                 "precipitation":[-1.0,0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[3,3]}}
                """);

        assertValoresInvalidos();
    }

    @Test
    void rechazaCodigoWmoFueraDeRango() {
        responder("""
                {"hourly":{"time":[1795402800,1795406400],
                 "precipitation":[0.0,0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[100,3]}}
                """);

        assertValoresInvalidos();
    }

    @Test
    void rechazaHorasDesordenadas() {
        responder("""
                {"hourly":{"time":[1795406400,1795402800],
                 "precipitation":[0.0,0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[3,3]}}
                """);

        assertValoresInvalidos();
    }

    @Test
    void rechazaHorasDuplicadas() {
        responder("""
                {"hourly":{"time":[1795402800,1795402800],
                 "precipitation":[0.0,0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[3,3]}}
                """);

        assertValoresInvalidos();
    }

    @Test
    void rechazaTiempoFueraDeRango() {
        responder("""
                {"hourly":{"time":[9223372036854775807,1795406400],
                 "precipitation":[0.0,0.0],
                 "wind_gusts_10m":[10.0,10.0],
                 "visibility":[10000.0,10000.0],
                 "weather_code":[3,3]}}
                """);

        assertValoresInvalidos();
    }

    @Test
    void traduceErroresDelProveedorAIndisponibilidad() {
        server.expect(requestTo(containsString("/v1/forecast"))).andRespond(withBadRequest());
        assertProveedorNoDisponible();

        setUp();
        server.expect(requestTo(containsString("/v1/forecast"))).andRespond(withServerError());
        assertProveedorNoDisponible();

        setUp();
        server.expect(requestTo(containsString("/v1/forecast")))
                .andRespond(withStatus(HttpStatus.FOUND));
        assertProveedorNoDisponible();
    }

    @Test
    void traduceFallaDeRedAIndisponibilidad() {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andRespond(withException(new IOException("conexión interrumpida")));

        assertProveedorNoDisponible();
    }

    @Test
    void traduceRespuestaMalformadaAIndisponibilidadSinExponerCoordenadas() {
        responder("respuesta-no-json");

        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ofHours(1)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessage("El servicio de clima no está disponible.")
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE))
                .satisfies(error -> assertThat(error.getMessage())
                        .doesNotContain("-31.4125", "-64.1982"));
        server.verify();
    }

    private void responder(String cuerpo) {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }

    private void assertRespuestaIncompleta() {
        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ofMinutes(30)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    private void assertValoresInvalidos() {
        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ofMinutes(30)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("inválidos");
        server.verify();
    }

    private void assertProveedorNoDisponible() {
        assertThatThrownBy(() -> client.consultar(coordenadas(), Duration.ofHours(1)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        server.verify();
    }

    private Coordenadas coordenadas() {
        return new Coordenadas(-31.4125, -64.1982);
    }

    private String respuestaValida(int horas) {
        String tiempos = valores(horas, indice -> String.valueOf(1795402800L + indice * 3600L));
        String lluvia = valores(horas, indice -> "0.0");
        String viento = valores(horas, indice -> "10.0");
        String visibilidad = valores(horas, indice -> "10000.0");
        String codigos = valores(horas, indice -> "3");
        return "{\"hourly\":{\"time\":[" + tiempos + "],"
                + "\"precipitation\":[" + lluvia + "],"
                + "\"wind_gusts_10m\":[" + viento + "],"
                + "\"visibility\":[" + visibilidad + "],"
                + "\"weather_code\":[" + codigos + "]}}";
    }

    private String valores(int cantidad, java.util.function.IntFunction<String> generador) {
        return IntStream.range(0, cantidad)
                .mapToObj(generador)
                .collect(Collectors.joining(","));
    }
}
