package backend.llegoya.commons.exception;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.CorrelationIdContext;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @AfterEach
    void tearDown() {
        CorrelationIdContext.clear();
    }

    @Test
    void mapeaBadRequestConCodigosEspecificosDeT04() {
        CorrelationIdContext.set("corr-400-ids");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/pedidos");
        request.setQueryString("ids=101,abc");

        BadRequestException ex = new BadRequestException(
                ErrorCodes.PARAMETRO_IDS_INVALIDO,
                "El parámetro 'ids' debe contener únicamente enteros positivos sin duplicados."
        );

        ResponseEntity<ErrorResponseDTO> response = handler.handleBusinessException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().code()).isEqualTo(ErrorCodes.PARAMETRO_IDS_INVALIDO);
        assertThat(response.getBody().path()).isEqualTo("/pedidos?ids=101,abc");
        assertThat(response.getBody().correlationId()).isEqualTo("corr-400-ids");
    }

    @Test
    void mapeaConflictExceptionConFormatoEstandarYCodigosT04() {
        CorrelationIdContext.set("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/pedidos/101/inicio-ruta");
        ConflictException ex = new ConflictException(
                ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                "El pedido 101 se encuentra en estado DEVUELTO y no admite inicio de ruta."
        );

        ResponseEntity<ErrorResponseDTO> response = handler.handleBusinessException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(409);
        assertThat(response.getBody().error()).isEqualTo("Conflict");
        assertThat(response.getBody().code()).isEqualTo(ErrorCodes.TRANSICION_ESTADO_INVALIDA);
        assertThat(response.getBody().path()).isEqualTo("/pedidos/101/inicio-ruta");
        assertThat(response.getBody().correlationId()).isEqualTo("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");
        assertThat(response.getBody().timestamp()).isNotNull();
    }

    @Test
    void mapeaResourceNotFoundIncluyendoQueryParams() {
        CorrelationIdContext.set("7c9e6679-7425-40de-944b-e07fc1f90ae7");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/pedidos");
        request.setQueryString("ids=101,999");
        ResourceNotFoundException ex = new ResourceNotFoundException(
                ErrorCodes.PEDIDOS_NO_ENCONTRADOS,
                "No existen pedidos registrados para los siguientes IDs: [999]."
        );

        ResponseEntity<ErrorResponseDTO> response = handler.handleBusinessException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(ErrorCodes.PEDIDOS_NO_ENCONTRADOS);
        assertThat(response.getBody().path()).isEqualTo("/pedidos?ids=101,999");
        assertThat(response.getBody().correlationId()).isEqualTo("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    }

    @Test
    void mapeaUnprocessableEntityUnauthorizedYForbiddenConCodigosT04() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/entregas");

        ResponseEntity<ErrorResponseDTO> r422 = handler.handleBusinessException(
                new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA, "Peso total supera capacidad."),
                request
        );
        ResponseEntity<ErrorResponseDTO> r401 = handler.handleBusinessException(
                new UnauthorizedException("Token JWT ausente o expirado."),
                request
        );
        ResponseEntity<ErrorResponseDTO> r403 = handler.handleBusinessException(
                new ForbiddenException("Se requiere rol OPERADOR_LOGISTICO."),
                request
        );

        assertThat(r422.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(r422.getBody().code()).isEqualTo(ErrorCodes.CAPACIDAD_EXCEDIDA);

        assertThat(r401.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(r401.getBody().code()).isEqualTo(ErrorCodes.NO_AUTENTICADO);

        assertThat(r403.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(r403.getBody().code()).isEqualTo(ErrorCodes.ACCESO_DENEGADO);
    }

    @Test
    void noExponeDetallesInternosEnJsonMalformado() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/entregas");
        HttpInputMessage input = new MockHttpInputMessage("{invalido}".getBytes(StandardCharsets.UTF_8));
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException(
                "JSON parse error: Cannot deserialize value of type `backend.llegoya.entregas.dto.PlanificarEntregaRequestDTO`",
                input
        );

        ResponseEntity<ErrorResponseDTO> response = handler.handleUnreadableMessage(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(ErrorCodes.SOLICITUD_INVALIDA);
        assertThat(response.getBody().message())
                .doesNotContain("backend.llegoya")
                .doesNotContain("PlanificarEntregaRequestDTO")
                .doesNotContain("Cannot deserialize");
    }

    @Test
    void noExponeTiposJavaEnParametrosInvalidosOAusentes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/pedidos/abc");
        Method dummyMethod = DummyController.class.getDeclaredMethod("obtenerPorId", Integer.class);
        MethodParameter param = new MethodParameter(dummyMethod, 0);

        MethodArgumentTypeMismatchException mismatchEx = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "id", param, new NumberFormatException("For input string: \"abc\"")
        );
        ResponseEntity<ErrorResponseDTO> mismatchResp = handler.handleTypeMismatch(mismatchEx, request);

        assertThat(mismatchResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mismatchResp.getBody().message())
                .isEqualTo("El parámetro 'id' tiene un formato inválido.")
                .doesNotContain("java.lang.Integer")
                .doesNotContain("NumberFormatException");

        MissingServletRequestParameterException missingEx =
                new MissingServletRequestParameterException("ids", "java.util.List");
        ResponseEntity<ErrorResponseDTO> missingResp = handler.handleMissingParameter(missingEx, request);

        assertThat(missingResp.getBody().message())
                .isEqualTo("Falta el parámetro obligatorio 'ids'.")
                .doesNotContain("java.util.List");
    }

    @Test
    void noExponeMensajesInternosEnIllegalArgumentNiExcepcionInesperada() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/entregas");

        ResponseEntity<ErrorResponseDTO> illegalResp = handler.handleIllegalArgument(
                new IllegalArgumentException("Index 5 out of bounds for length 2 in ArrayList"),
                request
        );
        assertThat(illegalResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(illegalResp.getBody().code()).isEqualTo(ErrorCodes.SOLICITUD_INVALIDA);
        assertThat(illegalResp.getBody().message()).doesNotContain("ArrayList");

        ResponseEntity<ErrorResponseDTO> unexpectedResp = handler.handleUnexpectedException(
                new RuntimeException("PSQLException: connection to localhost:5432 refused"),
                request
        );
        assertThat(unexpectedResp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(unexpectedResp.getBody().code()).isEqualTo(ErrorCodes.ERROR_INTERNO_SERVIDOR);
        assertThat(unexpectedResp.getBody().message())
                .doesNotContain("PSQLException")
                .doesNotContain("5432");
    }

    @SuppressWarnings("unused")
    private static class DummyController {
        void obtenerPorId(Integer id) {
        }
    }
}
