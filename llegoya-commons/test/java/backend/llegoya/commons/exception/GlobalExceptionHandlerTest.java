package backend.llegoya.commons.exception;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.CorrelationIdContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @AfterEach
    void tearDown() {
        CorrelationIdContext.clear();
    }

    @Test
    void mapeaConflictExceptionConFormatoEstandarYQueryString() {
        CorrelationIdContext.set("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/pedidos/101/inicio-ruta");
        ConflictException ex = new ConflictException(
                "TRANSICION_ESTADO_INVALIDA",
                "El pedido 101 se encuentra en estado DEVUELTO y no admite inicio de ruta."
        );

        ResponseEntity<ErrorResponseDTO> response = handler.handleBusinessException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(409);
        assertThat(response.getBody().error()).isEqualTo("Conflict");
        assertThat(response.getBody().code()).isEqualTo("TRANSICION_ESTADO_INVALIDA");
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
                "PEDIDOS_NO_ENCONTRADOS",
                "No existen pedidos registrados para los siguientes IDs: [999]."
        );

        ResponseEntity<ErrorResponseDTO> response = handler.handleBusinessException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("PEDIDOS_NO_ENCONTRADOS");
        assertThat(response.getBody().path()).isEqualTo("/pedidos?ids=101,999");
        assertThat(response.getBody().correlationId()).isEqualTo("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    }
}
