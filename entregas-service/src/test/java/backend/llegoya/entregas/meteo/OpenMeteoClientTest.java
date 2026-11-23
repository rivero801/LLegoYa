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
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OpenMeteoClientTest {
    private static final Instant SALIDA = Instant.ofEpochSecond(1795402800L);
    private static final String UNIDADES = """
            "hourly_units":{"time":"unixtime","precipitation":"mm","wind_gusts_10m":"km/h",
                            "visibility":"m","weather_code":"wmo code"},
            """.strip();
    private MockRestServiceServer server;
    private OpenMeteoClient client;

    @BeforeEach
    void setUp() {
        preparar(SALIDA);
    }

    private void preparar(Instant salida) {
        var builder = RestClient.builder().baseUrl("http://open-meteo.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OpenMeteoClient(builder.build(), Clock.fixed(salida, ZoneOffset.ofHours(-3)));
    }

    @Test
    void consultaPronosticoConParametrosReproducibles() {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("latitude", "-31.4125"))
                .andExpect(queryParam("longitude", "-64.1982"))
                .andExpect(queryParam("hourly", "precipitation,wind_gusts_10m,visibility,weather_code"))
                .andExpect(queryParam("start_hour", "2026-11-23T03:00"))
                .andExpect(queryParam("end_hour", "2026-11-23T04:00"))
                .andExpect(queryParam("timezone", "GMT"))
                .andExpect(queryParam("timeformat", "unixtime"))
                .andExpect(queryParam("wind_speed_unit", "kmh"))
                .andExpect(queryParam("precipitation_unit", "mm"))
                .andRespond(withSuccess(conUnidades("""
                        {"hourly":{"time":[1795402800,1795406400],
                         "precipitation":[0.0,21.5],
                         "wind_gusts_10m":[12.0,75.0],
                         "visibility":[10000.0,150.0],
                         "weather_code":[3,96]}}
                        """), MediaType.APPLICATION_JSON));

        var pronostico = client.consultar(coordenadas(), Duration.ofMinutes(30));

        assertThat(pronostico.horas()).containsExactly(
                new HoraClima(Instant.ofEpochSecond(1795402800L), 0.0, 12.0, 10000.0, 3, false, true),
                new HoraClima(Instant.ofEpochSecond(1795406400L), 21.5, 75.0, 150.0, 96, true, true, true));
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({
            "PT30M, 2, 04:00",
            "PT1H, 2, 04:00",
            "PT1H1S, 3, 05:00",
            "PT1H0.000000001S, 3, 05:00",
            "PT2H, 3, 05:00"
    })
    void calculaHorasDeConsultaSegunLaVentana(String duracion, int horas, String horaFinal) {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andExpect(queryParam("start_hour", "2026-11-23T03:00"))
                .andExpect(queryParam("end_hour", "2026-11-23T" + horaFinal))
                .andRespond(withSuccess(conUnidades(respuestaValida(horas)), MediaType.APPLICATION_JSON));

        assertThat(client.consultar(coordenadas(), Duration.parse(duracion)).horas()).hasSize(horas);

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
        assertFalla(Duration.ofDays(16).plusSeconds(1), "incompleta");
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
                .hasNoCause()
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE))
                .satisfies(error -> assertThat(error.getMessage())
                        .doesNotContain("-31.4125", "-64.1982"));
        server.verify();
    }

    @Test
    void calculaTramoFinalYEvaluaCadaVariableEnSuVentana() {
        preparar(Instant.parse("2026-11-23T09:11:00Z"));
        responderEnVentana("2026-11-23T09:00", "2026-11-23T11:00",
                serie(1795424400L, 3).replace("\"precipitation\":[0.0,0.0,0.0]", "\"precipitation\":[40,0,25]")
                        .replace("\"visibility\":[10000.0,10000.0,10000.0]", "\"visibility\":[10000,100,10000]")
                        .replace("\"weather_code\":[3,3,3]", "\"weather_code\":[97,97,99]"));

        var evaluacion = new ReglasClima().evaluar(client.consultar(coordenadas(), Duration.ofHours(1)));

        assertThat(evaluacion.apto()).isFalse();
        assertThat(evaluacion.alertas()).satisfiesExactly(
                alerta -> {
                    assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.LLUVIA_INTENSA);
                    assertThat(alerta.hora()).isEqualTo(Instant.parse("2026-11-23T11:00:00Z"));
                    assertThat(alerta.descripcion()).contains("hora meteorológica que termina", "25.0 mm/h");
                },
                alerta -> {
                    assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.VISIBILIDAD_REDUCIDA);
                    assertThat(alerta.hora()).isEqualTo(Instant.parse("2026-11-23T10:00:00Z"));
                    assertThat(alerta.descripcion()).doesNotContain("adyacente");
                },
                alerta -> {
                    assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.TORMENTA_CON_GRANIZO);
                    assertThat(alerta.hora()).isEqualTo(Instant.parse("2026-11-23T11:00:00Z"));
                    assertThat(alerta.descripcion()).contains("muestra horaria adyacente");
                });
        server.verify();
    }

    @Test
    void ignoraAgregadosQueTerminanEnLaSalidaEIncluyeInstantaneasEnLosLimites() {
        responderEnVentana("2026-11-23T03:00", "2026-11-23T04:00",
                respuestaValida(2).replace("\"wind_gusts_10m\":[10.0,10.0]", "\"wind_gusts_10m\":[90,10]")
                .replace("\"weather_code\":[3,3]", "\"weather_code\":[96,99]"));

        var pronostico = client.consultar(coordenadas(), Duration.ofHours(1));
        assertThat(pronostico.horas()).extracting(HoraClima::evaluarHoraPrecedente).containsExactly(false, true);
        assertThat(pronostico.horas()).extracting(HoraClima::evaluarInstantaneos).containsExactly(true, true);
        assertThat(pronostico.horas()).extracting(HoraClima::instantaneaAdyacente).containsExactly(false, false);
        assertThat(new ReglasClima().evaluar(pronostico).alertas()).extracting(AlertaClima::tipo)
                .containsExactly(TipoAlertaClima.TORMENTA_CON_GRANIZO);
        server.verify();
    }

    @Test
    void rechazaElRecorrido0911SinLaUltimaHora() {
        preparar(Instant.parse("2026-11-23T09:11:00Z"));
        responderEnVentana("2026-11-23T09:00", "2026-11-23T11:00", serie(1795424400L, 2));
        assertFalla(Duration.ofHours(1), "incompleta");
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(longs = {-86400, 86400})
    void rechazaSeriesDesplazadasAunqueSeanConsecutivas(long desplazamiento) {
        responder(serie(SALIDA.getEpochSecond() + desplazamiento, 2));
        assertRespuestaIncompleta();
    }

    @Test
    void rechazaUnHuecoEnLaSerieEsperada() {
        responder(respuestaValida(2).replace("1795406400", "1795410000"));
        assertRespuestaIncompleta();
    }

    @Test
    void rechazaMuestrasFueraDeGrillaAunqueEstenSeparadasPorUnaHora() {
        responder(serie(SALIDA.getEpochSecond() + 30, 2));
        assertValoresInvalidos();
    }

    @Test
    void consultaExtremosAdyacentesAunqueElRecorridoNoContengaUnaHoraExacta() {
        preparar(Instant.parse("2026-11-23T09:11:00Z"));
        responderEnVentana("2026-11-23T09:00", "2026-11-23T10:00", serie(1795424400L, 2));
        var pronostico = client.consultar(coordenadas(), Duration.ofMinutes(29));
        assertThat(pronostico.horas()).extracting(HoraClima::evaluarHoraPrecedente).containsExactly(false, true);
        assertThat(pronostico.horas()).extracting(HoraClima::evaluarInstantaneos).containsExactly(true, true);
        assertThat(pronostico.horas()).extracting(HoraClima::instantaneaAdyacente).containsExactly(true, true);
        assertThat(new ReglasClima().evaluar(pronostico).apto()).isTrue();
        server.verify();
    }

    @ParameterizedTest(name = "salida 09:{0}, duración {1} min")
    @MethodSource("recorridosCortos")
    void evaluaRecorridosCortosConPronosticoCompleto(int minutoSalida, int duracionMinutos) {
        Instant horaInicial = Instant.parse("2026-11-23T12:00:00Z");
        preparar(horaInicial.plusSeconds(60L * minutoSalida));
        int cantidadHoras = minutoSalida + duracionMinutos <= 60 ? 2 : 3;
        responderEnVentana("2026-11-23T12:00", cantidadHoras == 2 ? "2026-11-23T13:00" : "2026-11-23T14:00",
                serie(horaInicial.getEpochSecond(), cantidadHoras));

        var pronostico = client.consultar(coordenadas(), Duration.ofMinutes(duracionMinutos));
        assertThat(pronostico.horas()).hasSize(cantidadHoras).allMatch(HoraClima::evaluarInstantaneos);
        assertThat(new ReglasClima().evaluar(pronostico).apto()).isTrue();
        server.verify();
    }

    private static Stream<Arguments> recorridosCortos() {
        return IntStream.of(0, 1, 11, 30, 55, 59).boxed()
                .flatMap(salida -> IntStream.of(1, 5, 10, 20, 30, 45, 59, 60)
                        .mapToObj(duracion -> Arguments.of(salida, duracion)));
    }

    @Test
    void solicitaElSiguienteCierreSiLaLlegadaSuperaLaHoraPorUnNanosegundo() {
        responderEnVentana("2026-11-23T03:00", "2026-11-23T05:00", respuestaValida(3));
        var horas = client.consultar(coordenadas(), Duration.ofHours(1).plusNanos(1)).horas();
        assertThat(horas).extracting(HoraClima::evaluarHoraPrecedente).containsExactly(false, true, true);
        assertThat(horas).extracting(HoraClima::instantaneaAdyacente).containsExactly(false, false, true);
        server.verify();
    }

    @Test
    void consultaEnUtcCuandoLaVentanaCruzaMedianoche() {
        preparar(Instant.parse("2026-11-23T23:50:00Z"));
        Instant medianoche = Instant.parse("2026-11-24T00:00:00Z");
        responderEnVentana("2026-11-23T23:00", "2026-11-24T01:00",
                serie(medianoche.minusSeconds(3600).getEpochSecond(), 3));

        var horas = client.consultar(coordenadas(), Duration.ofMinutes(20)).horas();
        assertThat(horas).extracting(HoraClima::hora)
                .containsExactly(medianoche.minusSeconds(3600), medianoche, medianoche.plusSeconds(3600));
        assertThat(horas).extracting(HoraClima::instantaneaAdyacente).containsExactly(true, false, true);
        assertThat(horas).extracting(HoraClima::evaluarHoraPrecedente).containsExactly(false, true, true);
        server.verify();
    }

    @Test
    void permiteHastaLaUltimaMuestraDelHorizonteYRechazaElSiguienteNanosegundo() {
        Duration hastaUltimaHora = Duration.ofHours(380);
        responderEnVentana("2026-11-23T03:00", "2026-12-08T23:00", respuestaValida(381));

        assertThat(client.consultar(coordenadas(), hastaUltimaHora).horas()).hasSize(381);
        assertFalla(hastaUltimaHora.plusNanos(1), "incompleta");
        assertFalla(Duration.ofDays(16).minusNanos(1), "incompleta");
        assertFalla(Duration.ofSeconds(Long.MAX_VALUE), "incompleta");
        server.verify();
    }

    @Test
    void rechazaInstantesNoRepresentablesSinConsultar() {
        preparar(Instant.MAX);
        assertFalla(Duration.ofHours(1), "incompleta");
        preparar(Instant.parse("+10000-01-01T00:00:00Z"));
        assertFalla(Duration.ofHours(1), "incompleta");
        server.verify();
    }

    @Test
    void rechazaUnidadesAusentesOPresentesSoloEnParte() {
        responderSinCambios(respuestaValida(2));
        assertRespuestaIncompleta();
        setUp();
        responderSinCambios(conUnidades(respuestaValida(2)).replace("\"visibility\":\"m\",", ""));
        assertRespuestaIncompleta();
    }

    @ParameterizedTest
    @CsvSource({
            "precipitation, mm, inch", "wind_gusts_10m, km/h, m/s",
            "visibility, m, km", "time, unixtime, iso8601", "weather_code, wmo code, otro"
    })
    void rechazaUnidadesIncompatibles(String campo, String unidad, String otraUnidad) {
        String original = "\"%s\":\"%s\"".formatted(campo, unidad);
        String corregido = "\"%s\":\"%s\"".formatted(campo, otraUnidad);
        responderSinCambios(conUnidades(respuestaValida(2)).replace(original, corregido));
        assertValoresInvalidos();
    }

    @ParameterizedTest
    @ValueSource(strings = {"95.9", "96.9", "95.0000000000000000001", "42", "98", "100", "null", "\"97\""})
    void rechazaCodigosQueNoSonEnterosReconocidos(String codigo) {
        responder(respuestaValida(2).replace("\"weather_code\":[3,3]", "\"weather_code\":[3," + codigo + "]"));
        assertValoresInvalidos();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e400", "-1e-400", "\"0\"", "true"})
    void rechazaMagnitudesFueraDeDominioODeTipoIncompatible(String valor) {
        responder(respuestaValida(2).replace("\"precipitation\":[0.0,0.0]", "\"precipitation\":[0," + valor + "]"));
        assertValoresInvalidos();
    }

    @ParameterizedTest
    @CsvSource({"97,0,true", "97.0,25,false", "96,0,false", "99,0,false"})
    void conservaCodigosValidosYReglasRN02(String codigo, int lluvia, boolean apto) {
        responder(respuestaValida(2).replace("\"weather_code\":[3,3]", "\"weather_code\":[3," + codigo + "]")
                .replace("\"precipitation\":[0.0,0.0]", "\"precipitation\":[0," + lluvia + "]"));
        var evaluacion = new ReglasClima().evaluar(client.consultar(coordenadas(), Duration.ofHours(1)));
        assertThat(evaluacion.apto()).isEqualTo(apto);
        if (!apto) {
            assertThat(evaluacion.alertas()).extracting(AlertaClima::tipo)
                    .containsExactly(lluvia == 25 ? TipoAlertaClima.LLUVIA_INTENSA : TipoAlertaClima.TORMENTA_CON_GRANIZO);
        }
        server.verify();
    }

    private void responderEnVentana(String inicio, String fin, String cuerpo) {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andExpect(queryParam("start_hour", inicio))
                .andExpect(queryParam("end_hour", fin))
                .andRespond(withSuccess(conUnidades(cuerpo), MediaType.APPLICATION_JSON));
    }

    private void responder(String cuerpo) {
        responderSinCambios(conUnidades(cuerpo));
    }

    private void responderSinCambios(String cuerpo) {
        server.expect(requestTo(containsString("/v1/forecast")))
                .andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }

    private String conUnidades(String cuerpo) {
        String limpio = cuerpo.stripLeading();
        if (limpio.startsWith("{\"hourly\"")) {
            return "{" + UNIDADES + limpio.substring(1);
        }
        return cuerpo;
    }

    private void assertRespuestaIncompleta() {
        assertFalla(Duration.ofMinutes(30), "incompleta");
        server.verify();
    }

    private void assertValoresInvalidos() {
        assertFalla(Duration.ofMinutes(30), "inválidos");
        server.verify();
    }

    private void assertProveedorNoDisponible() {
        assertFalla(Duration.ofHours(1), "no está disponible");
        server.verify();
    }

    private void assertFalla(Duration duracion, String mensaje) {
        assertThatThrownBy(() -> client.consultar(coordenadas(), duracion))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining(mensaje)
                .satisfies(error -> {
                    var negocio = (BusinessException) error;
                    assertThat(negocio.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(negocio.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                });
    }

    private Coordenadas coordenadas() {
        return new Coordenadas(-31.4125, -64.1982);
    }

    private String respuestaValida(int horas) {
        return serie(SALIDA.getEpochSecond(), horas);
    }

    private String serie(long inicio, int horas) {
        String tiempos = valores(horas, indice -> String.valueOf(inicio + indice * 3600L));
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
