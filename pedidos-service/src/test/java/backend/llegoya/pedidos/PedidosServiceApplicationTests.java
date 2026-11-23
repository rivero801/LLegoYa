package backend.llegoya.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
})
class PedidosServiceApplicationTests {

    @MockitoBean
    private PedidoRepository pedidoRepository;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;

    @MockitoBean
    private DepositoClient depositoClient;

    @MockitoBean
    private PedidoWriter pedidoWriter;

    @Autowired
    private CorrelationIdFilter correlationIdFilter;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Test
    void contextLoadsConBeansDeCommons() {
        assertThat(correlationIdFilter).isNotNull();
        assertThat(globalExceptionHandler).isNotNull();
    }
}
