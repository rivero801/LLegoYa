package backend.llegoya.pedidos;

import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.dto.ResultadoIntentoPedidoDTO;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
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
    private DepositoClient depositos;

    @MockitoBean
    private PedidoWriter writer;

    @Test
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void patchIntentoFallidoDevuelveElResultadoYPropagaLaClave() throws Exception {
        when(writer.registrarIntentoFallido(eq(42), any(IntentoFallidoRequestDTO.class),
                eq("parada-501-fallo")))
                .thenReturn(new ResultadoIntentoPedidoDTO(42, 3, "DEVUELTO"));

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
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(42))
                .andExpect(jsonPath("$.estado").value("DEVUELTO"))
                .andExpect(jsonPath("$.cantIntentosFallidos").value(3));

        verify(writer).registrarIntentoFallido(eq(42), any(IntentoFallidoRequestDTO.class),
                eq("parada-501-fallo"));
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

        verify(writer, never()).registrarIntentoFallido(eq(42), any(), any());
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

        verify(writer, never()).registrarIntentoFallido(eq(42), any(), any());
    }
}
