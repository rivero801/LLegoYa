package backend.llegoya.gateway;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.HeaderConstants;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ApiGatewayApplicationTests {

    @Test
    void contextLoadsYTiposDeCommonsDisponibles() {
        ErrorResponseDTO error = ErrorResponseDTO.of(
                401,
                "Unauthorized",
                "NO_AUTENTICADO",
                "Token ausente",
                "/pedidos",
                "corr-gw-1"
        );
        assertThat(HeaderConstants.CORRELATION_ID_HEADER).isEqualTo("X-Correlation-Id");
        assertThat(error.status()).isEqualTo(401);
    }
}
