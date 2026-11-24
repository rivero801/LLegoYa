package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.api.HistorialEstadoPedidoResponse;
import backend.llegoya.pedidos.api.SeguimientoPedidoResponse;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PedidoServiceT38Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final HistoricoEstadoPedidoRepository historicos = mock(HistoricoEstadoPedidoRepository.class);
    private final PedidoService service = new PedidoService(
            pedidos, historicos, mock(DepositoClient.class), mock(PedidoWriter.class));

    @Test
    void devuelveElHistorialEnElOrdenDelRepositorioConSusFechas() {
        Instant creado = Instant.parse("2026-11-20T12:00:00Z");
        Instant inicioRuta = Instant.parse("2026-11-20T14:00:00Z");
        when(pedidos.existsById(42)).thenReturn(true);
        when(historicos.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(42))
                .thenReturn(List.of(
                        new HistoricoEstadoPedido(new Estado("PENDIENTE", "PEDIDO"), creado, inicioRuta),
                        new HistoricoEstadoPedido(new Estado("EN_RUTA", "PEDIDO"), inicioRuta, null)));

        var resultado = service.historialEstados(42);

        assertThat(resultado).containsExactly(
                new HistorialEstadoPedidoResponse("PENDIENTE", creado, inicioRuta),
                new HistorialEstadoPedidoResponse("EN_RUTA", inicioRuta, null));
        verify(historicos).findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(42);
    }

    @Test
    void rechazaHistorialDePedidoInexistenteAntesDeConsultarEventos() {
        when(pedidos.existsById(404)).thenReturn(false);

        assertThatThrownBy(() -> service.historialEstados(404))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        verify(historicos, never()).findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(404);
    }

    @Test
    void seguimientoDevuelveEstadoYFechaSinExponerDatosDelPedido() {
        Instant creado = Instant.parse("2026-11-20T12:00:00Z");
        Pedido pedido = new Pedido(4, null, "Destinatario privado", 2.0, 0.1,
                10000.0, false, "token-seguro", creado);
        pedido.setNroPedido(42);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado("EN_RUTA", "PEDIDO"), creado, null));
        when(pedidos.findByTokenSeguimiento("token-seguro")).thenReturn(Optional.of(pedido));

        var resultado = service.seguimiento("token-seguro");

        assertThat(resultado).isEqualTo(new SeguimientoPedidoResponse(42, "EN_RUTA", creado));
    }

    @Test
    void rechazaTokenVacioYTokenDesconocido() {
        assertThatThrownBy(() -> service.seguimiento("  "))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verify(pedidos, never()).findByTokenSeguimiento("  ");

        when(pedidos.findByTokenSeguimiento("token-invalido")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.seguimiento("token-invalido"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }
}
