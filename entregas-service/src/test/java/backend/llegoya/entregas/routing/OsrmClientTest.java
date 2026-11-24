package backend.llegoya.entregas.routing;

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
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OsrmClientTest {
    private MockRestServiceServer server;
    private OsrmClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://osrm.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OsrmClient(builder.build());
    }

    @Test
    void devuelveOrdenDistanciaYDuracionDeUnaRutaReproducible() {
        server.expect(requestTo(containsString(
                        "/trip/v1/driving/-64.1982,-31.4125;-64.2345,-31.3662;-64.1888,-31.4201")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("roundtrip", "false"))
                .andExpect(queryParam("source", "first"))
                .andExpect(queryParam("destination", "any"))
                .andExpect(queryParam("overview", "false"))
                .andRespond(withSuccess("""
                        {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                         "waypoints":[{"waypoint_index":0},{"waypoint_index":2},{"waypoint_index":1}]}
                        """, MediaType.APPLICATION_JSON));

        RutaPlanificada ruta = client.calcularRuta(origen(), destinos());

        assertThat(ruta.ordenDestinos()).containsExactly(1, 0);
        assertThat(ruta.distanciaMetros()).isEqualTo(12500.5);
        assertThat(ruta.duracionSegundos()).isEqualTo(1430.2);
        server.verify();
    }

    @Test
    void rechazaRespuestaIncompletaDeOsrm() {
        responder("{\"code\":\"Ok\",\"trips\":[],\"waypoints\":[]}");

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaCuerpoNuloComoRespuestaIncompleta() {
        responder("null");

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaTripNuloComoRespuestaIncompleta() {
        responder("""
                {"code":"Ok","trips":[null],
                 "waypoints":[{"waypoint_index":0},{"waypoint_index":2},{"waypoint_index":1}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaWaypointNuloComoRespuestaIncompleta() {
        responder("""
                {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                 "waypoints":[{"waypoint_index":0},null,{"waypoint_index":1}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaCantidadDeWaypointsQueNoCoincideConLosDestinos() {
        responder("""
                {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                 "waypoints":[{"waypoint_index":0},{"waypoint_index":1}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaDistanciaODuracionInvalidas() {
        responder("""
                {"code":"Ok","trips":[{"distance":-1,"duration":1430.2}],
                 "waypoints":[{"waypoint_index":0},{"waypoint_index":2},{"waypoint_index":1}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("distancia o duración inválidas");
        server.verify();
    }

    @Test
    void rechazaOrigenQueNoEsLaPrimeraParada() {
        responder("""
                {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                 "waypoints":[{"waypoint_index":1},{"waypoint_index":2},{"waypoint_index":0}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("origen válido");
        server.verify();
    }

    @Test
    void rechazaIndicesDeParadasFueraDeRango() {
        responder("""
                {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                 "waypoints":[{"waypoint_index":0},{"waypoint_index":3},{"waypoint_index":1}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("orden completo");
        server.verify();
    }

    @Test
    void rechazaIndicesDeParadasIncompletos() {
        responder("""
                {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                 "waypoints":[{"waypoint_index":0},{"waypoint_index":1},{"waypoint_index":1}]}
                """);

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("orden completo");
        server.verify();
    }

    @Test
    void rechazaCodigoDeErrorDeOsrmComoIndisponibilidad() {
        responder("{\"code\":\"NoRoute\",\"trips\":[],\"waypoints\":[]}");

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("no pudo calcular");
        server.verify();
    }

    @Test
    void traduceErrorRemotoAIndisponibilidad() {
        server.expect(ExpectedCount.times(3), requestTo(containsString("/trip/v1/driving/")))
                .andRespond(withServerError());

        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void traduceSolicitudRechazadaPorOsrmAIndisponibilidad() {
        server.expect(requestTo(containsString("/trip/v1/driving/")))
                .andRespond(withBadRequest());

        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void traduceRedireccionAIndisponibilidad() {
        server.expect(requestTo(containsString("/trip/v1/driving/")))
                .andRespond(withStatus(HttpStatus.FOUND));

        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void traduceFallaDeRedAIndisponibilidad() {
        server.expect(ExpectedCount.times(3), requestTo(containsString("/trip/v1/driving/")))
                .andRespond(withException(new IOException("conexión interrumpida")));

        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void traduceRespuestaMalformadaAIndisponibilidadSinExponerCoordenadas() {
        responder("respuesta-no-json");

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessage("El servicio de rutas no está disponible.")
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE))
                .satisfies(error -> assertThat(error.getMessage()).doesNotContain("-31.4125", "-64.1982"));
        server.verify();
    }

    @Test
    void rechazaEntradaInvalidaSinLlamarAlProveedor() {
        assertThatThrownBy(() -> client.calcularRuta(null, destinos()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("origen");
        assertThatThrownBy(() -> client.calcularRuta(origen(), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("destino");
        assertThatThrownBy(() -> client.calcularRuta(origen(), Arrays.asList(origen(), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("vacío");
        assertThatThrownBy(() -> client.calcularRuta(new PuntoRuta(91, -64.1982), destinos()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coordenadas");
        server.verify();
    }

    private void responder(String cuerpo) {
        server.expect(requestTo(containsString("/trip/v1/driving/")))
                .andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }

    private void assertProveedorNoDisponible() {
        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private PuntoRuta origen() {
        return new PuntoRuta(-31.4125, -64.1982);
    }

    private List<PuntoRuta> destinos() {
        return List.of(new PuntoRuta(-31.3662, -64.2345), new PuntoRuta(-31.4201, -64.1888));
    }
}
