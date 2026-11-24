package backend.llegoya.pedidos;

import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.ComandoPedidoAplicado;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc(addFilters = false)
class PedidoIntentoFallidoT18HttpTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PedidoRepository pedidos;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicos;

    @MockitoBean
    private DireccionRepository direcciones;

    @MockitoBean
    private EstadoRepository estados;

    @MockitoBean
    private ComandoPedidoAplicadoRepository comandos;

    @MockitoBean
    private DepositoClient depositos;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    private final Map<Integer, ComandoPedidoAplicado> comandosAplicados = new HashMap<>();
    private Pedido pedidoActual;

    @BeforeEach
    void prepararPedidoEnRuta() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        comandosAplicados.clear();
        Instant fechaInicio = Instant.parse("2026-11-20T14:00:00Z");
        Direccion direccion = new Direccion("Calle Uno", 10, null, null, null,
                "Córdoba", "Córdoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(1);
        pedidoActual = new Pedido(4, direccion, "Ana Sosa", 2.0, 0.1, 10000.0,
                false, "token-seguro", fechaInicio);
        pedidoActual.setNroPedido(42);
        pedidoActual.setCantIntentosFallidos(2);
        pedidoActual.setIdEntregaActual(70);
        pedidoActual.addHistorico(new HistoricoEstadoPedido(new Estado("EN_RUTA", "PEDIDO"), fechaInicio, null));

        when(pedidos.findWithLockByNroPedido(42)).thenAnswer(call -> Optional.of(pedidoActual));
        when(pedidos.save(any(Pedido.class))).thenAnswer(call -> call.getArgument(0));
        when(estados.findByNombreAndAmbito(anyString(), eq("PEDIDO")))
                .thenAnswer(call -> Optional.of(new Estado(call.getArgument(0), "PEDIDO")));
        when(comandos.findByCodParadaAndTipo(anyInt(), anyString())).thenAnswer(call -> {
            ComandoPedidoAplicado command = comandosAplicados.get(call.getArgument(0));
            return command != null && command.getTipo().equals(call.getArgument(1))
                    ? Optional.of(command) : Optional.empty();
        });
        when(comandos.existsByCodParadaAndTipo(anyInt(), anyString())).thenAnswer(call -> {
            ComandoPedidoAplicado command = comandosAplicados.get(call.getArgument(0));
            return command != null && command.getTipo().equals(call.getArgument(1));
        });
        when(comandos.save(any(ComandoPedidoAplicado.class))).thenAnswer(call -> {
            ComandoPedidoAplicado command = call.getArgument(0);
            comandosAplicados.put(command.getCodParada(), command);
            return command;
        });
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void endpointProcesaLaClaveYElReintentoNoDuplicaElIntento() throws Exception {
        String body = """
                {
                  "idEntrega": 70,
                  "codParada": 501,
                  "motivo": "Domicilio cerrado",
                  "fechaIntento": "2026-11-20T15:10:00Z"
                }
                """;

        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(patch("/pedidos/42/intento-fallido")
                            .header("X-Idempotency-Key", "parada-501-fallo")
                            .contentType("application/json")
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.nroPedido").value(42))
                    .andExpect(jsonPath("$.estado").value("DEVUELTO"))
                    .andExpect(jsonPath("$.cantIntentosFallidos").value(3));
        }

        verify(pedidos, times(1)).save(any(Pedido.class));
        verify(comandos, times(1)).save(any(ComandoPedidoAplicado.class));
        org.assertj.core.api.Assertions.assertThat(pedidoActual.getHistoricos()).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(pedidoActual.getCantIntentosFallidos()).isEqualTo(3);
        org.assertj.core.api.Assertions.assertThat(comandosAplicados).containsKey(501);
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void patchIntentoFallidoRequiereClaveDeIdempotencia() throws Exception {
        mvc.perform(patch("/pedidos/42/intento-fallido")
                        .contentType("application/json")
                        .content("""
                                {
                                  "idEntrega": 70,
                                  "codParada": 501,
                                  "motivo": "Domicilio cerrado",
                                  "fechaIntento": "2026-11-20T15:10:00Z"
                                }
                                """))
                .andExpect(status().isBadRequest());

        verify(pedidos, never()).findWithLockByNroPedido(anyInt());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void servicioRechazaUnaClaveQueNoIdentificaLaParadaYOperacion() throws Exception {
        mvc.perform(patch("/pedidos/42/intento-fallido")
                        .header("X-Idempotency-Key", "clave-distinta")
                        .contentType("application/json")
                        .content("""
                                {
                                  "idEntrega": 70,
                                  "codParada": 501,
                                  "motivo": "Domicilio cerrado",
                                  "fechaIntento": "2026-11-20T15:10:00Z"
                                }
                                """))
                .andExpect(status().isBadRequest());

        verify(pedidos, never()).findWithLockByNroPedido(anyInt());
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    @WithMockUser(roles = "OPERADOR_LOGISTICO")
    void patchIntentoFallidoRechazaRolesNoTecnicos() throws Exception {
        mvc.perform(patch("/pedidos/42/intento-fallido")
                        .header("X-Idempotency-Key", "parada-501-fallo")
                        .contentType("application/json")
                        .content("""
                                {
                                  "idEntrega": 70,
                                  "codParada": 501,
                                  "motivo": "Domicilio cerrado",
                                  "fechaIntento": "2026-11-20T15:10:00Z"
                                }
                                """))
                .andExpect(status().isForbidden());

        verify(pedidos, never()).findWithLockByNroPedido(anyInt());
    }
}
