package backend.llegoya.pedidos;

import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc(addFilters = false)
class PedidoApiT19HttpTest {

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
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void patchInicioRutaValidoDevuelve200YDelegaPedidoYEntrega() throws Exception {
        when(writer.iniciarRuta(42, 70, 501, "parada-501-inicio-ruta")).thenReturn(response("EN_RUTA"));

        mvc.perform(patch("/pedidos/42/inicio-ruta")
                        .header("X-Idempotency-Key", "parada-501-inicio-ruta")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 70, "codParada": 501}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(42))
                .andExpect(jsonPath("$.estado").value("EN_RUTA"));

        verify(writer).iniciarRuta(42, 70, 501, "parada-501-inicio-ruta");
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void patchEntregaValidaPropagaFechaYDevuelveEntregado() throws Exception {
        Instant fecha = Instant.parse("2026-11-20T14:35:00Z");
        when(writer.confirmarEntrega(42, 70, 501, fecha, "parada-501-entrega"))
                .thenReturn(response("ENTREGADO"));

        mvc.perform(patch("/pedidos/42/entrega")
                        .header("X-Idempotency-Key", "parada-501-entrega")
                        .contentType("application/json")
                        .content("""
                                {
                                  "idEntrega": 70,
                                  "codParada": 501,
                                  "fechaEntrega": "2026-11-20T14:35:00Z"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ENTREGADO"));

        verify(writer).confirmarEntrega(42, 70, 501, fecha, "parada-501-entrega");
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void patchInternosRechazanIdsCuerposYClavesInvalidasCon400() throws Exception {
        mvc.perform(patch("/pedidos/42/inicio-ruta")
                        .header("X-Idempotency-Key", "clave-incorrecta")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 70, "codParada": 501}
                                """))
                .andExpect(status().isBadRequest());

        mvc.perform(patch("/pedidos/42/entrega")
                        .header("X-Idempotency-Key", "parada-501-entrega")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 0, "codParada": 501, "fechaEntrega": null}
                                """))
                .andExpect(status().isBadRequest());

        mvc.perform(patch("/pedidos/0/inicio-ruta")
                        .header("X-Idempotency-Key", "parada-501-inicio-ruta")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 70, "codParada": 501}
                                """))
                .andExpect(status().isBadRequest());

        verify(writer, never()).iniciarRuta(any(), any(), any(), any());
        verify(writer, never()).confirmarEntrega(any(), any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "OPERADOR_LOGISTICO")
    void comandosInternosRechazanRolesFuncionalesCon403() throws Exception {
        mvc.perform(patch("/pedidos/42/inicio-ruta")
                        .header("X-Idempotency-Key", "parada-501-inicio-ruta")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 70, "codParada": 501}
                                """))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/pedidos/42/entrega")
                        .header("X-Idempotency-Key", "parada-501-entrega")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 70, "codParada": 501, "fechaEntrega": "2026-11-20T14:35:00Z"}
                                """))
                .andExpect(status().isForbidden());

        mvc.perform(get("/pedidos").param("ids", "42"))
                .andExpect(status().isForbidden());

        verify(writer, never()).iniciarRuta(any(), any(), any(), any());
        verify(writer, never()).confirmarEntrega(any(), any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void getPedidosPorLoteDevuelveResumenYRechazaIdsInvalidosOInexistentes() throws Exception {
        when(pedidos.findAllById(List.of(42, 43))).thenReturn(List.of(
                pedido(42, "PENDIENTE"), pedido(43, "EN_RUTA")));
        when(pedidos.findAllById(List.of(42, 999))).thenReturn(List.of(pedido(42, "PENDIENTE")));

        mvc.perform(get("/pedidos").param("ids", "42,43"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nroPedido").value(42))
                .andExpect(jsonPath("$[1].nroPedido").value(43));
        mvc.perform(get("/pedidos").param("ids", "42,42"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/pedidos").param("ids", "42,999"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/pedidos").param("ids", "42,43").param("estado", "PENDIENTE"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/pedidos").param("ids", "42,43").param("idDeposito", "4"))
                .andExpect(status().isBadRequest());

        verify(pedidos).findAllById(List.of(42, 43));
    }

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void conflictoDeTransicionSePropagaComo409() throws Exception {
        when(writer.iniciarRuta(42, 70, 501, "parada-501-inicio-ruta"))
                .thenThrow(new backend.llegoya.commons.exception.BusinessException(
                HttpStatus.CONFLICT, "TRANSICION_ESTADO_INVALIDA", "El pedido ya fue entregado."));

        mvc.perform(patch("/pedidos/42/inicio-ruta")
                        .header("X-Idempotency-Key", "parada-501-inicio-ruta")
                        .contentType("application/json")
                        .content("""
                                {"idEntrega": 70, "codParada": 501}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));
    }

    private PedidoResponse response(String estado) {
        return new PedidoResponse(42, 4, "Destinatario", 1.0, 0.1,
                100.0, false, estado, null, Instant.parse("2026-01-01T12:00:00Z"), 0);
    }

    private Pedido pedido(Integer id, String estado) {
        Direccion direccion = new Direccion("Calle", 10, null, null, null,
                "Córdoba", "Córdoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(id);
        Pedido pedido = new Pedido(4, direccion, "Destinatario", 1.0, 0.1, 100.0,
                false, "token-oculto", Instant.parse("2026-01-01T12:00:00Z"));
        pedido.setNroPedido(id);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado(estado, "PEDIDO"),
                pedido.getFechaCreacion(), null));
        return pedido;
    }
}
