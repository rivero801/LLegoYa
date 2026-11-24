package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PedidoServiceT38Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final HistoricoEstadoPedidoRepository historicos = mock(HistoricoEstadoPedidoRepository.class);
    private final PedidoService service = new PedidoService(
            pedidos, historicos, mock(DepositoClient.class), mock(PedidoWriter.class));

    @Test
    void conservaElOrdenRecibidoDelRepositorioYDevuelveSusFechas() {
        Instant creado = Instant.parse("2026-11-20T12:00:00Z");
        Instant inicioRuta = Instant.parse("2026-11-20T14:00:00Z");
        when(pedidos.existsById(42)).thenReturn(true);
        when(historicos.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(42))
                .thenReturn(List.of(
                        new HistoricoEstadoPedido(new Estado("EN_RUTA", "PEDIDO"), inicioRuta, null),
                        new HistoricoEstadoPedido(new Estado("PENDIENTE", "PEDIDO"), creado, inicioRuta)));

        var resultado = service.historialEstados(42);

        assertThat(resultado).containsExactly(
                new HistorialEstadoPedidoResponse("EN_RUTA", inicioRuta, null),
                new HistorialEstadoPedidoResponse("PENDIENTE", creado, inicioRuta));
        verify(historicos).findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(42);
    }

    @Test
    void rechazaHistorialDePedidoInexistenteAntesDeConsultarEventos() {
        when(pedidos.existsById(404)).thenReturn(false);

        assertThatThrownBy(() -> service.historialEstados(404))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(business.getCode()).isEqualTo(ErrorCodes.RECURSO_NO_ENCONTRADO);
                });

        verify(historicos, never()).findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(404);
    }

    @Test
    void seguimientoDevuelveEstadoYFechaSinExponerDatosDelPedido() {
        Instant creado = Instant.parse("2026-11-20T12:00:00Z");
        Instant inicioPendiente = Instant.parse("2026-11-20T12:15:00Z");
        Instant inicioEnRuta = Instant.parse("2026-11-20T14:00:00Z");
        Pedido pedido = new Pedido(4, null, "Destinatario privado", 2.0, 0.1,
                10000.0, false, "token-seguro", creado);
        pedido.setNroPedido(42);
        pedido.addHistorico(new HistoricoEstadoPedido(
                new Estado("PENDIENTE", "PEDIDO"), inicioPendiente, inicioEnRuta));
        pedido.addHistorico(new HistoricoEstadoPedido(
                new Estado("EN_RUTA", "PEDIDO"), inicioEnRuta, null));
        when(pedidos.findByTokenSeguimiento("token-seguro")).thenReturn(Optional.of(pedido));

        var resultado = service.seguimiento("token-seguro");

        assertThat(resultado.estado()).isEqualTo("EN_RUTA");
        assertThat(resultado.fechaCreacion()).isEqualTo(creado);
        assertThat(resultado).isEqualTo(new SeguimientoPedidoResponse(42, "EN_RUTA", creado));
    }

    @Test
    void rechazaTokenNuloSinConsultarElRepositorio() {
        assertThatThrownBy(() -> service.seguimiento(null))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(business.getCode()).isEqualTo(ErrorCodes.SOLICITUD_INVALIDA);
                });

        verifyNoInteractions(pedidos);
    }

    @Test
    void rechazaTokenVacioSinConsultarElRepositorio() {
        assertThatThrownBy(() -> service.seguimiento("  "))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(business.getCode()).isEqualTo(ErrorCodes.SOLICITUD_INVALIDA);
                });

        verifyNoInteractions(pedidos);
    }

    @Test
    void rechazaTokenDesconocidoConCodigoDeRecursoNoEncontrado() {
        when(pedidos.findByTokenSeguimiento("token-invalido")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.seguimiento("token-invalido"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(business.getCode()).isEqualTo(ErrorCodes.RECURSO_NO_ENCONTRADO);
                });
        verify(pedidos).findByTokenSeguimiento("token-invalido");
    }
}
