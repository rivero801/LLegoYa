package backend.llegoya.entregas.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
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
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("roundtrip", "false"))
                .andExpect(queryParam("source", "first"))
                .andExpect(queryParam("destination", "any"))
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
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andRespond(withSuccess("{\"code\":\"Ok\",\"trips\":[],\"waypoints\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaTripNuloComoRespuestaIncompleta() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andRespond(withSuccess("""
                        {"code":"Ok","trips":[null],
                         "waypoints":[{"waypoint_index":0},{"waypoint_index":2},{"waypoint_index":1}]}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaWaypointNuloComoRespuestaIncompleta() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andRespond(withSuccess("""
                        {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                         "waypoints":[{"waypoint_index":0},null,{"waypoint_index":1}]}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("incompleta");
        server.verify();
    }

    @Test
    void rechazaIndicesDeParadasFueraDeRango() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andRespond(withSuccess("""
                        {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                         "waypoints":[{"waypoint_index":0},{"waypoint_index":3},{"waypoint_index":1}]}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("orden completo");
        server.verify();
    }

    @Test
    void rechazaIndicesDeParadasIncompletos() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andRespond(withSuccess("""
                        {"code":"Ok","trips":[{"distance":12500.5,"duration":1430.2}],
                         "waypoints":[{"waypoint_index":0},{"waypoint_index":1},{"waypoint_index":1}]}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("orden completo");
        server.verify();
    }

    @Test
    void traduceErrorRemotoAIndisponibilidad() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/trip/v1/driving/")))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.calcularRuta(origen(), destinos()))
                .isInstanceOf(ExternalServiceUnavailableException.class);
        server.verify();
    }

    private PuntoRuta origen() {
        return new PuntoRuta(-31.4125, -64.1982);
    }

    private List<PuntoRuta> destinos() {
        return List.of(new PuntoRuta(-31.3662, -64.2345), new PuntoRuta(-31.4201, -64.1888));
    }
}
