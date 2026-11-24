package backend.llegoya.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;

@SpringBootTest(
    properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
    },
    classes = {CorrelationIdFilter.class, GlobalExceptionHandler.class}
)
@AutoConfigureMockMvc
class PedidosServiceApplicationTests {

    @MockitoBean
    private PedidoRepository pedidoRepository;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;

    @MockitoBean
    private DepositoClient depositoClient;

    @MockitoBean
    private PendingOperacionRepository pendingOperacionRepository;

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


import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(
    properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
    },
    classes = {CorrelationIdFilter.class, GlobalExceptionHandler.class}
)
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
})


import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;

@AutoConfigureMockMvc

    @MockitoBean
    private PedidoRepository pedidoRepository;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;

    @MockitoBean
    private DepositoClient depositoClient;

    @MockitoBean
    private PendingOperacionRepository pendingOperacionRepository;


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
