package backend.llegoya.commons.exception;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.HeaderConstants;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = GlobalExceptionHandlerHttpTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "debug=false"})
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerHttpTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SENSITIVE_DETAIL = "password=secreto-sintetico token=token-sintetico SQL=SELECT_privado";
    private static final String SENSITIVE_QUERY = "token=token-query-sintetico";

    @LocalServerPort
    private int port;

    @Test
    void devuelve404ConCorrelacionParaUnaRutaInexistente() throws Exception {
        var response = send("GET", "/ruta-inexistente?" + SENSITIVE_QUERY, null, null, null);
        var error = assertError(response, 404, ErrorCodes.RECURSO_NO_ENCONTRADO);
        assertThat(error.path()).isEqualTo("/ruta-inexistente");
        assertThat(response.body()).doesNotContain(SENSITIVE_QUERY);
        assertThat(UUID.fromString(error.correlationId()).toString()).isEqualTo(error.correlationId());
    }

    @Test
    void conserva404ExplicitoSinReflejarTokenDeSeguimiento() throws Exception {
        var response = send("GET", "/seguimiento/token-seguimiento-sintetico", null, null, null);
        var error = assertError(response, 404, ErrorCodes.RECURSO_NO_ENCONTRADO);
        assertThat(error.path()).isEqualTo("/seguimiento/{token}");
        assertThat(response.body()).doesNotContain("token-seguimiento-sintetico", SENSITIVE_DETAIL);
    }

    @Test
    void distingueValidacionDeParametroYDeRetorno() throws Exception {
        var input = send("GET", "/pruebas/parametro?cantidad=0", null, null, null);
        assertError(input, 400, ErrorCodes.VALIDACION_INVALIDA);

        var result = send("GET", "/pruebas/retorno", null, null, null);
        assertError(result, 500, ErrorCodes.ERROR_INTERNO_SERVIDOR);
    }

    @Test
    void conserva400YValidaElCuerpo() throws Exception {
        var response = send("PATCH", "/pruebas/datos", MediaType.APPLICATION_JSON_VALUE, "{\"nombre\":\"\"}", null);
        assertThat(assertError(response, 400, ErrorCodes.VALIDACION_INVALIDA).message()).contains("nombre");
    }

    @Test
    void conservaAllowEn405() throws Exception {
        var response = send("GET", "/pruebas/datos", null, null, null);
        assertError(response, 405, ErrorCodes.METODO_NO_PERMITIDO);
        assertThat(response.headers().firstValue(HttpHeaders.ALLOW)).contains("PATCH");
    }

    @Test
    void conservaAcceptYAcceptPatchEn415() throws Exception {
        var response = send("PATCH", "/pruebas/datos", MediaType.TEXT_PLAIN_VALUE, "prueba", null);
        assertError(response, 415, ErrorCodes.TIPO_CONTENIDO_NO_SOPORTADO);
        assertThat(response.headers().firstValue(HttpHeaders.ACCEPT)).contains(MediaType.APPLICATION_JSON_VALUE);
        assertThat(response.headers().firstValue(HttpHeaders.ACCEPT_PATCH)).contains(MediaType.APPLICATION_JSON_VALUE);
    }

    @Test
    void conserva503YProtegeLosDetallesDeExcepcionesYDeCorrelacionEnLogs(CapturedOutput output) throws Exception {
        String correlationId = "cabecera-no-confiable-sintetica";
        var unavailable = send("GET", "/pruebas/no-disponible?" + SENSITIVE_QUERY, null, null, correlationId);
        var error = assertError(unavailable, 503, ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
        assertThat(error.correlationId()).isEqualTo(correlationId);
        assertThat(error.message()).isEqualTo("Un servicio necesario no está disponible temporalmente.");

        var unexpected = send("GET", "/pruebas/inesperada", null, null, null);
        var internalError = assertError(unexpected, 500, ErrorCodes.ERROR_INTERNO_SERVIDOR);
        assertThat(unavailable.body() + unexpected.body())
                .doesNotContain("secreto-sintetico", "token-sintetico", "SELECT_privado", "causa-sintetica", SENSITIVE_QUERY);
        assertThat(output.getAll())
                .contains("exceptionType=ExternalServiceUnavailableException correlationId=sha256:")
                .contains("exceptionType=IllegalStateException correlationId=" + internalError.correlationId())
                .doesNotContain("secreto-sintetico", "token-sintetico", "SELECT_privado",
                        "causa-sintetica", SENSITIVE_QUERY, correlationId);
    }

    @Test
    void conservaSoloIdsNumericosEnElPathContractual() throws Exception {
        var valid = send("GET", "/pedidos?" + SENSITIVE_QUERY + "&ids=101%2C999", null, null, null);
        var notFound = assertError(valid, 404, ErrorCodes.PEDIDOS_NO_ENCONTRADOS);
        assertThat(notFound.path()).isEqualTo("/pedidos?ids=101,999");
        assertThat(notFound.message()).contains("[999]");

        var invalid = send("GET", "/pedidos?ids=101,token-en-ids-sintetico", null, null, null);
        assertThat(assertError(invalid, 400, ErrorCodes.PARAMETRO_IDS_INVALIDO).path()).isEqualTo("/pedidos");
        assertThat(invalid.body()).doesNotContain("token-en-ids-sintetico");
    }

    private HttpResponse<String> send(String method, String path, String contentType, String body, String correlationId)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) {
            request.header(HttpHeaders.CONTENT_TYPE, contentType);
        }
        if (correlationId != null) {
            request.header(HeaderConstants.CORRELATION_ID_HEADER, correlationId);
        }
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private ErrorResponseDTO assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE)).hasValueSatisfying(
                value -> assertThat(value).startsWith(MediaType.APPLICATION_JSON_VALUE));
        var error = JSON.readValue(response.body(), ErrorResponseDTO.class);
        assertThat(error.status()).isEqualTo(status);
        assertThat(error.code()).isEqualTo(code);
        assertThat(error.correlationId()).isNotBlank();
        assertThat(response.headers().firstValue(HeaderConstants.CORRELATION_ID_HEADER)).contains(error.correlationId());
        return error;
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
        SecurityAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class
    })
    @Import(TestController.class)
    static class Application {
    }

    record Datos(@NotBlank String nombre) {
    }

    @RestController
    static class TestController {

        @PatchMapping(path = "/pruebas/datos", consumes = MediaType.APPLICATION_JSON_VALUE)
        String datos(@Valid @RequestBody Datos datos) {
            return datos.nombre();
        }

        @GetMapping("/pruebas/parametro")
        int cantidad(@RequestParam @Min(1) int cantidad) {
            return cantidad;
        }

        @GetMapping("/pruebas/retorno")
        @NotBlank
        String resultado() {
            return "";
        }

        @GetMapping("/pruebas/no-disponible")
        String noDisponible() {
            throw new ExternalServiceUnavailableException(SENSITIVE_DETAIL, new IllegalStateException("causa-sintetica"));
        }

        @GetMapping("/pruebas/inesperada")
        String inesperada() {
            throw new IllegalStateException(SENSITIVE_DETAIL);
        }

        @GetMapping("/seguimiento/{token}")
        String seguimiento() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, SENSITIVE_DETAIL);
        }

        @GetMapping("/pedidos")
        String pedidos(@RequestParam String ids) {
            if (ids.equals("101,999")) {
                throw new ResourceNotFoundException(ErrorCodes.PEDIDOS_NO_ENCONTRADOS,
                        "No existen pedidos registrados para los siguientes IDs: [999].");
            }
            throw new BadRequestException(ErrorCodes.PARAMETRO_IDS_INVALIDO, "Los IDs deben ser enteros positivos.");
        }
    }
}
