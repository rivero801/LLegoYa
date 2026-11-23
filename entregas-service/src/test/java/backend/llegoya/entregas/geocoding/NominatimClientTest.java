package backend.llegoya.entregas.geocoding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class NominatimClientTest {
    private MockRestServiceServer server;
    private NominatimClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://nominatim.test")
                .defaultHeader(HttpHeaders.USER_AGENT, "LlegoYa-test/1.0")
                .defaultHeader(HttpHeaders.ACCEPT_LANGUAGE, "es-AR");
        server = MockRestServiceServer.bindTo(builder).build();
        var properties = new NominatimProperties(true, "http://nominatim.test", Duration.ofSeconds(1),
                Duration.ofSeconds(1), "ar", "LlegoYa-test/1.0", "es-AR");
        client = new NominatimClient(builder.build(), properties);
    }

    @Test
    void geocodificaDireccionYCodificaCadaValorDeConsulta() {
        server.expect(request -> {
                    String rawQuery = request.getURI().getRawQuery();
                    assertThat(rawQuery).contains("C%C3%B3rdoba");
                    String query = URLDecoder.decode(rawQuery, StandardCharsets.UTF_8);
                    assertThat(query).contains("q=Av. Colón 1234, Córdoba, Córdoba")
                            .contains("format=jsonv2").contains("limit=1").contains("countrycodes=ar");
                    assertThat(request.getHeaders().getFirst(HttpHeaders.USER_AGENT)).isEqualTo("LlegoYa-test/1.0");
                    assertThat(request.getHeaders().getFirst(HttpHeaders.ACCEPT_LANGUAGE)).isEqualTo("es-AR");
                })
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"lat\":\"-31.4135\",\"lon\":\"-64.1811\"}]", MediaType.APPLICATION_JSON));

        assertThat(client.geocodificar(direccionValida())).isEqualTo(new Coordenadas(-31.4135, -64.1811));
        server.verify();
    }

    @Test
    void preservaMasLlavesYEscapeDelPrefijoConfigurado() {
        var builder = RestClient.builder().baseUrl("http://nominatim.test/private%20provider");
        server = MockRestServiceServer.bindTo(builder).build();
        var properties = new NominatimProperties(true, "http://nominatim.test/private%20provider",
                Duration.ofSeconds(1), Duration.ofSeconds(1), "ar", "LlegoYa-test/1.0", "es-AR");
        client = new NominatimClient(builder.build(), properties);
        server.expect(request -> {
                    assertThat(request.getURI().getRawPath()).isEqualTo("/private%20provider/search");
                    assertThat(request.getURI().getRawQuery()).contains("q=Av.%20%2B%20%7BPrueba%7D%201234");
                })
                .andRespond(withSuccess("[{\"lat\":\"-31.4135\",\"lon\":\"-64.1811\"}]", MediaType.APPLICATION_JSON));

        DireccionDTO direccion = new DireccionDTO(88, "Av. + {Prueba}", 1234, null, null, null,
                "Córdoba", "Córdoba", "X5000", null, null);
        assertThat(client.geocodificar(direccion)).isEqualTo(new Coordenadas(-31.4135, -64.1811));
        server.verify();
    }

    @Test
    void rechazaDireccionIncompletaAntesDeLlamarAlProveedor() {
        assertThatThrownBy(() -> client.geocodificar(new DireccionDTO(88, null, 1234, null, null,
                null, "Córdoba", "Córdoba", "X5000", null, null)))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasMessageContaining("requiere calle");
        server.verify();
    }

    @Test
    void rechazaSoloRespuestaVaciaComoDireccionNoGeocodificable() {
        server.expect(request -> { }).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        assertGeocodificacionFallida();
        server.verify();
    }

    @Test
    void traduceRespuestaNulaONulaDentroDeLaListaAIndisponibilidad() {
        server.expect(request -> { }).andRespond(withSuccess("null", MediaType.APPLICATION_JSON));
        assertProveedorNoDisponible();
        server.verify();

        setUp();
        server.expect(request -> { }).andRespond(withSuccess("[null]", MediaType.APPLICATION_JSON));
        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void traduceRespuestaSinContenidoDelProveedorAIndisponibilidad() {
        server.expect(request -> { }).andRespond(withStatus(HttpStatus.NO_CONTENT));

        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void traduceRespuestaConCoordenadasIncompletasOInvalidasAIndisponibilidad() {
        server.expect(request -> { }).andRespond(withSuccess("[{\"lat\":null,\"lon\":\"-64.1811\"}]", MediaType.APPLICATION_JSON));
        assertProveedorNoDisponible();
        server.verify();

        setUp();
        server.expect(request -> { }).andRespond(withSuccess("[{\"lat\":\"91\",\"lon\":\"-64.1811\"}]", MediaType.APPLICATION_JSON));
        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void erroresDelProveedorIncluido404SonIndisponibilidad() {
        server.expect(request -> { }).andRespond(withBadRequest());
        assertProveedorNoDisponible();
        server.verify();

        setUp();
        server.expect(request -> { }).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertProveedorNoDisponible();
        server.verify();

        setUp();
        server.expect(request -> { }).andRespond(withServerError());
        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void proveedorDeshabilitadoNoHaceLlamadasRemotas() {
        var disabled = new NominatimProperties(false, "", Duration.ofSeconds(1), Duration.ofSeconds(1),
                "ar", "LlegoYa-test/1.0", "es-AR");
        client = new NominatimClient(RestClient.create(), disabled);

        assertProveedorNoDisponible();
    }

    @Test
    void rechazaRedireccionYLimiteDelProveedorComoIndisponibilidad() {
        server.expect(request -> { }).andRespond(withStatus(HttpStatus.FOUND));
        assertProveedorNoDisponible();
        server.verify();

        setUp();
        server.expect(request -> { }).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertProveedorNoDisponible();
        server.verify();
    }

    @Test
    void noExponeLaDireccionAnteUnaRespuestaMalformadaDelProveedor() {
        server.expect(request -> { }).andRespond(withSuccess("respuesta-no-json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.geocodificar(direccionValida()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessage("El servicio de geocodificación no está disponible.");
        server.verify();
    }

    private void assertGeocodificacionFallida() {
        assertThatThrownBy(() -> client.geocodificar(direccionValida()))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(error -> ((BusinessException) error).getCode())
                .isEqualTo("GEOCODIFICACION_FALLIDA");
    }

    private void assertProveedorNoDisponible() {
        assertThatThrownBy(() -> client.geocodificar(direccionValida()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private DireccionDTO direccionValida() {
        return new DireccionDTO(88, "Av. Colón", 1234, null, null, null,
                "Córdoba", "Córdoba", "X5000", null, null);
    }
}
