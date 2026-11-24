package backend.llegoya.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
class PedidosServiceApplicationTests {

    @MockitoBean
    private PedidoRepository pedidoRepository;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;

    @MockitoBean
    private DepositoClient depositoClient;

    @MockitoBean
    private PedidoWriter pedidoWriter;

    @MockitoBean
    private PendingOperacionRepository pendingOperacionRepository;

    @Autowired
    private CorrelationIdFilter correlationIdFilter;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Autowired
    private MockMvc mvc;

    @Test
    void contextLoadsConBeansDeCommons() {
        assertThat(correlationIdFilter).isNotNull();
        assertThat(globalExceptionHandler).isNotNull();
    }

    @Test
    void publicaContratoOpenApiYErroresDeAutenticacionEstandarizados() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.info.title").value("LlegoYa - Servicio de Pedidos"))
                .andExpect(jsonPath("$.components.securitySchemes.BearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ErrorResponseDTO").exists())
                .andExpect(jsonPath("$.paths['/pedidos'].get").exists());

        mvc.perform(get("/pedidos"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("NO_AUTENTICADO"))
                .andExpect(jsonPath("$.path").value("/pedidos"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }
}
