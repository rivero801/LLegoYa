package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PedidoServiceTest {
    private final PedidoRepository pedidoRepository = mock(PedidoRepository.class);
    private final PendingOperacionService pendingOperacionService = mock(PendingOperacionService.class);
    private final PedidoService service = new PedidoService(
            pedidoRepository, mock(HistoricoEstadoPedidoRepository.class),
<<<<<<< HEAD
            mock(DepositoClient.class), mock(PedidoWriter.class), mock(PendingOperacionService.class));
=======
            mock(DepositoClient.class), mock(PedidoWriter.class), pendingOperacionService);
>>>>>>> 7035ab775ee86f55a11bda8f3649ee518ba0ddfc

    @Test
    void consultaPorLoteConservaOrdenYDevuelveElContratoDeResumen() {
        Pedido primero = pedido(1, "PENDIENTE", 4);
        Pedido segundo = pedido(2, "EN_RUTA", 5);
        when(pedidoRepository.findAllById(List.of(2, 1))).thenReturn(List.of(primero, segundo));

        var respuesta = service.buscarPorIds("2,1");

        assertThat(respuesta).extracting(dto -> dto.nroPedido()).containsExactly(2, 1);
        assertThat(respuesta.getFirst().estado()).isEqualTo("EN_RUTA");
        assertThat(respuesta.getFirst().direccionDestino().idDireccion()).isEqualTo(5);
    }

    @Test
    void rechazaIdsVaciosNoPositivosDuplicadosONoNumericos() {
        for (String ids : List.of("", "1,0", "1,1", "abc", "1,")) {
            assertThatThrownBy(() -> service.buscarPorIds(ids))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(error -> {
                        BusinessException business = (BusinessException) error;
                        assertThat(business.getStatus().value()).isEqualTo(400);
                        assertThat(business.getCode()).isEqualTo("PARAMETRO_IDS_INVALIDO");
                    });
        }
    }

    @Test
    void rechazaElLoteCompletoCuandoFaltaUnPedido() {
        when(pedidoRepository.findAllById(List.of(1, 999))).thenReturn(List.of(pedido(1, "PENDIENTE", 4)));

        assertThatThrownBy(() -> service.buscarPorIds("1,999"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus().value()).isEqualTo(404);
                    assertThat(business.getCode()).isEqualTo("PEDIDOS_NO_ENCONTRADOS");
                    assertThat(business.getMessage()).contains("[999]");
                });
    }

    private Pedido pedido(Integer id, String estado, Integer idDireccion) {
        Direccion direccion = new Direccion("Calle", 10, null, null, null, "Córdoba", "Córdoba", "5000", null, null);
        direccion.setIdDireccion(idDireccion);
        Estado actual = new Estado(estado, "PEDIDO");
        Pedido pedido = new Pedido(4, direccion, "Destinatario", 1.0, 0.1, 100.0, false,
                "token-no-devuelto", Instant.now());
        pedido.setNroPedido(id);
        pedido.addHistorico(new HistoricoEstadoPedido(actual, Instant.now(), null));
        return pedido;
    }
}
