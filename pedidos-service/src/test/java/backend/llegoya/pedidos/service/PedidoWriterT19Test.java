package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PedidoWriterT19Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DireccionRepository direcciones = mock(DireccionRepository.class);
    private final EstadoRepository estados = mock(EstadoRepository.class);
    private final ComandoPedidoAplicadoRepository comandos = mock(ComandoPedidoAplicadoRepository.class);
    private final PedidoWriter writer = new PedidoWriter(pedidos, direcciones, estados, comandos);

    @Test
    void confirmaEntregaRegistrandoLaFechaInformadaPorEntregas() {
        Instant inicioRuta = Instant.parse("2026-11-20T14:00:00Z");
        Instant fechaEntrega = Instant.parse("2026-11-20T14:35:00Z");
        Pedido pedido = pedidoEnRuta(inicioRuta);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(estados.findByNombreAndAmbito("ENTREGADO", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("ENTREGADO", "PEDIDO")));
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.confirmarEntrega(42, 70, fechaEntrega);

        assertThat(response.estado()).isEqualTo("ENTREGADO");
        assertThat(pedido.getHistoricos()).hasSize(2);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isEqualTo(fechaEntrega);
        assertThat(pedido.getHistoricos().getLast().getFechaInicio()).isEqualTo(fechaEntrega);
        verify(pedidos).save(pedido);
    }

    @Test
    void rechazaFechaDeEntregaAnteriorAlInicioDeRutaSinPersistir() {
        Instant inicioRuta = Instant.parse("2026-11-20T14:00:00Z");
        Pedido pedido = pedidoEnRuta(inicioRuta);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(estados.findByNombreAndAmbito("ENTREGADO", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("ENTREGADO", "PEDIDO")));

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70,
                Instant.parse("2026-11-20T13:59:59Z")))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(business.getCode()).isEqualTo("SOLICITUD_INVALIDA");
                });

        assertThat(pedido.getHistoricos()).hasSize(1);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isNull();
        verify(pedidos, never()).save(any(Pedido.class));
    }

    private Pedido pedidoEnRuta(Instant inicioRuta) {
        Direccion direccion = new Direccion("Calle Uno", 10, null, null, null,
                "Córdoba", "Córdoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(1);
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 2.0, 0.1,
                10000.0, false, "token-seguro", inicioRuta.minusSeconds(3600));
        pedido.setNroPedido(42);
        pedido.setIdEntregaActual(70);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado("EN_RUTA", "PEDIDO"), inicioRuta, null));
        return pedido;
    }
}
