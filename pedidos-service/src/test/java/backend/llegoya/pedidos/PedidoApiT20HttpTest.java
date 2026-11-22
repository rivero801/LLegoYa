package backend.llegoya.pedidos;

import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc(addFilters = false)
class PedidoApiT20HttpTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PedidoRepository pedidos;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicos;

    @MockitoBean
    private DepositoClient depositos;

    @MockitoBean
    private PedidoWriter writer;

    @Test
    @WithMockUser(roles = "OPERADOR_LOGISTICO")
    void historialDevuelveSoloEstadosYFechasEnOrdenCronologico() throws Exception {
        Instant creada = Instant.parse("2026-11-20T12:00:00Z");
        Instant enRuta = Instant.parse("2026-11-20T14:00:00Z");
        when(pedidos.existsById(42)).thenReturn(true);
        when(historicos.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(42)).thenReturn(List.of(
                new HistoricoEstadoPedido(new Estado("PENDIENTE", "PEDIDO"), creada, enRuta),
                new HistoricoEstadoPedido(new Estado("EN_RUTA", "PEDIDO"), enRuta, null)));

        mvc.perform(get("/pedidos/42/historial-estados"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[0].fechaInicio").value("2026-11-20T12:00:00Z"))
                .andExpect(jsonPath("$[0].fechaFin").value("2026-11-20T14:00:00Z"))
                .andExpect(jsonPath("$[1].estado").value("EN_RUTA"))
                .andExpect(jsonPath("$[1].fechaInicio").value("2026-11-20T14:00:00Z"))
                .andExpect(jsonPath("$[1].fechaFin").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$[0].destinatario").doesNotExist());
    }

    @Test
    @WithMockUser(roles = "OPERADOR_LOGISTICO")
    void historialDePedidoInexistenteDevuelve404() throws Exception {
        when(pedidos.existsById(999)).thenReturn(false);

        mvc.perform(get("/pedidos/999/historial-estados"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "REPARTIDOR")
    void historialRechazaRolSinPermiso() throws Exception {
        mvc.perform(get("/pedidos/42/historial-estados"))
                .andExpect(status().isForbidden());
    }

    @Test
    void seguimientoPublicoNoExponeDatosPersonalesYTokenInvalidoDevuelve404() throws Exception {
        Pedido pedido = pedidoConDatosPersonales();
        when(pedidos.findByTokenSeguimiento("token-seguro")).thenReturn(Optional.of(pedido));

        mvc.perform(get("/seguimiento/token-seguro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(42))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.fechaCreacion").value("2026-11-20T12:00:00Z"))
                .andExpect(jsonPath("$.destinatario").doesNotExist())
                .andExpect(jsonPath("$.direccionDestino").doesNotExist())
                .andExpect(jsonPath("$.tokenSeguimiento").doesNotExist())
                .andExpect(jsonPath("$.cantIntentosFallidos").doesNotExist());

        mvc.perform(get("/seguimiento/token-invalido"))
                .andExpect(status().isNotFound());
    }

    private Pedido pedidoConDatosPersonales() {
        Direccion direccion = new Direccion("Calle Privada", 123, null, null, null,
                "Centro", "Cordoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(9);
        Pedido pedido = new Pedido(4, direccion, "Nombre Privado", 1.0, 0.1, 100.0,
                false, "token-seguro", Instant.parse("2026-11-20T12:00:00Z"));
        pedido.setNroPedido(42);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado("PENDIENTE", "PEDIDO"),
                pedido.getFechaCreacion(), null));
        return pedido;
    }
}
