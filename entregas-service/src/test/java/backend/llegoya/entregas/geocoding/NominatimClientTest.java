package backend.llegoya.entregas.geocoding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class NominatimClientTest {
    private MockRestServiceServer server;
    private NominatimClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://nominatim.test");
        server = MockRestServiceServer.bindTo(builder).build();
        var properties = new NominatimProperties("http://nominatim.test", Duration.ofSeconds(1),
                Duration.ofSeconds(1), "ar", "test-agent");
        client = new NominatimClient(builder.build(), properties);
    }

    @Test
    void geocodificaDireccionValida() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/search")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"lat\":\"-31.4135\",\"lon\":\"-64.1811\"}]", MediaType.APPLICATION_JSON));

        assertThat(client.geocodificar(direccionValida())).isEqualTo(new Coordenadas(-31.4135, -64.1811));
        server.verify();
    }

    @Test
    void rechazaDireccionIncompletaAntesDeLlamarAlProveedor() {
        assertThatThrownBy(() -> client.geocodificar(new DireccionDTO(88, null, "", null, null,
                null, "Córdoba", "Córdoba", null, null, null)))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasMessageContaining("requiere calle");
        server.verify();
    }

    @Test
    void rechazaRespuestaVaciaComoDireccionNoGeocodificable() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/search")))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.geocodificar(direccionValida()))
                .isInstanceOf(UnprocessableEntityException.class);
        server.verify();
    }

    @Test
    void traduceErrorRemotoAIndisponibilidad() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/search")))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.geocodificar(direccionValida()))
                .isInstanceOf(ExternalServiceUnavailableException.class);
        server.verify();
    }

    private DireccionDTO direccionValida() {
        return new DireccionDTO(88, 1234, "Av. Colón", null, null, null,
                "Córdoba", "Córdoba", "X5000", null, null);
    }
}
