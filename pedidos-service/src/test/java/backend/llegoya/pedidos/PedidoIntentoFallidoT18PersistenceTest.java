package backend.llegoya.pedidos;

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
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP + PostgreSQL test for the T18 idempotency key and real transaction boundary. */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@EnabledIf("isPostgresRunning")
class PedidoIntentoFallidoT18PersistenceTest {
    @Autowired MockMvc mvc;
    @Autowired PedidoRepository pedidos;
    @Autowired DireccionRepository direcciones;
    @Autowired EstadoRepository estados;
    @Autowired HistoricoEstadoPedidoRepository historicos;
    @Autowired ComandoPedidoAplicadoRepository comandos;

    static boolean isPostgresRunning() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 5432), 500);
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @WithMockUser(roles = "INTERNAL_SERVICE")
    void procesaLaClaveConPostgresYConservaElComandoAnteReintentoHttp() throws Exception {
        Direccion direccion = direcciones.save(new Direccion("Calle Uno", 10, null, null, null,
                "Centro", "Córdoba", "5000", -31.4, -64.2));
        Instant fechaInicio = Instant.parse("2026-11-20T14:00:00Z");
        Pedido pedido = new Pedido(7, direccion, "Ana Sosa", 2.0, 0.1,
                10000.0, false, "t18-it-" + UUID.randomUUID(), fechaInicio);
        pedido.setCantIntentosFallidos(2);
        pedido.setIdEntregaActual(70);
        pedido.addHistorico(new HistoricoEstadoPedido(
                estados.findByNombreAndAmbito("EN_RUTA", "PEDIDO").orElseThrow(), fechaInicio, null));
        pedido = pedidos.saveAndFlush(pedido);
        Integer nroPedido = pedido.getNroPedido();
        int codParada = Math.toIntExact(Math.floorMod(System.nanoTime(), 1_000_000_000L)) + 1;
        Instant fechaIntento = Instant.parse("2026-11-20T15:10:00.123456Z");
        String clave = "parada-" + codParada + "-fallo";
        String body = """
                {"idEntrega":70,"codParada":%d,"motivo":"Domicilio cerrado","fechaIntento":"%s"}
                """.formatted(codParada, fechaIntento);

        try {
            for (int retry = 0; retry < 2; retry++) {
                mvc.perform(patch("/pedidos/{id}/intento-fallido", nroPedido)
                                .header("X-Idempotency-Key", clave)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.cantIntentosFallidos").value(3))
                        .andExpect(jsonPath("$.estado").value("DEVUELTO"));
            }

            assertThat(pedidos.findById(nroPedido).orElseThrow().getCantIntentosFallidos()).isEqualTo(3);
            assertThat(historicos.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(nroPedido))
                    .hasSize(2);
            ComandoPedidoAplicado comando = comandos.findByCodParadaAndTipo(
                    codParada, ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO).orElseThrow();
            assertThat(comando.getFechaIntento()).isEqualTo(fechaIntento);

            var fechaDistinta = fechaIntento.plusSeconds(1);
            String payloadDistinto = """
                    {"idEntrega":70,"codParada":%d,"motivo":"Domicilio cerrado","fechaIntento":"%s"}
                    """.formatted(codParada, fechaDistinta);
            mvc.perform(patch("/pedidos/{id}/intento-fallido", nroPedido)
                            .header("X-Idempotency-Key", clave)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payloadDistinto))
                    .andExpect(status().isConflict());
            assertThat(comandos.findByCodParadaAndTipo(
                    codParada, ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO).orElseThrow().getFechaIntento())
                    .isEqualTo(fechaIntento);
        } finally {
            comandos.findByCodParadaAndTipo(codParada, ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO)
                    .ifPresent(comandos::delete);
            historicos.deleteAll(historicos.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(nroPedido));
            pedidos.deleteById(nroPedido);
            direcciones.deleteById(direccion.getIdDireccion());
        }
    }
}
