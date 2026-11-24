package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.api.ActualizarPedidoRequest;
import backend.llegoya.pedidos.api.DireccionPedidoRequest;
import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PedidoServiceT16Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DepositoClient depositos = mock(DepositoClient.class);
    private final PedidoWriter writer = mock(PedidoWriter.class);
    private final PendingOperacionService pendingOperacionService = mock(PendingOperacionService.class);
    private final PedidoService service = new PedidoService(
            pedidos, mock(HistoricoEstadoPedidoRepository.class), depositos, writer, pendingOperacionService);

    @Test
    void validaPedidoEstadoYDepositoAntesDeDelegarActualizacion() {
        ActualizarPedidoRequest request = request();
        PedidoResponse response = response();
        when(pedidos.existsById(42)).thenReturn(true);
        when(pedidos.findEstadoActualByNroPedido(42)).thenReturn(Optional.of("PENDIENTE"));
        when(writer.actualizar(42, request)).thenReturn(response);

        assertThat(service.actualizar(42, request)).isSameAs(response);

        verify(depositos).validarActivo(8);
        verify(writer).actualizar(42, request);
    }

    @Test
    void rechazaActualizacionDePedidoInexistenteAntesDeConsultarDeposito() {
        when(pedidos.existsById(404)).thenReturn(false);

        assertThatThrownBy(() -> service.actualizar(404, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        verify(depositos, never()).validarActivo(8);
        verify(writer, never()).actualizar(org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rechazaActualizacionCuandoElEstadoActualNoEsPendiente() {
        when(pedidos.existsById(42)).thenReturn(true);
        when(pedidos.findEstadoActualByNroPedido(42)).thenReturn(Optional.of("EN_RUTA"));

        assertThatThrownBy(() -> service.actualizar(42, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(business.getCode()).isEqualTo("TRANSICION_ESTADO_INVALIDA");
                });

        verify(depositos, never()).validarActivo(8);
        verify(writer, never()).actualizar(org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void delegaCancelacionAlWriterTransaccional() {
        PedidoResponse response = response();
        when(writer.cancelar(42)).thenReturn(response);

        assertThat(service.cancelar(42)).isSameAs(response);

        verify(writer).cancelar(42);
    }

    private ActualizarPedidoRequest request() {
        return new ActualizarPedidoRequest(8, "Lucía Gómez", 3.5, 0.12, 25000.0, true,
                new DireccionPedidoRequest("Av. Siempre Viva", 742, "2", "B", "Centro",
                        "Córdoba", "Córdoba", "5000", -31.41, -64.18));
    }

    private PedidoResponse response() {
        return new PedidoResponse(42, 8, "Lucía Gómez", 3.5, 0.12, 25000.0, true,
                "PENDIENTE", null, null, 0);
    }
}
