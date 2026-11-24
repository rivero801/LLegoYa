package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.entregas.entity.ComandoPendiente;
import backend.llegoya.entregas.entity.ComandoPendiente.Envio;
import backend.llegoya.entregas.pedidos.PedidosClient;
import backend.llegoya.entregas.pedidos.TipoComandoPedido;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProcesadorComandosPedidosTest {
    private static final String CLAVE = "parada-10-entrega";
    private static final String PAYLOAD = "{\"idEntrega\":4,\"codParada\":10,\"fechaEntrega\":\"2026-11-24T08:00:00Z\"}";

    @Mock ComandoPendienteTransacciones transacciones;
    @Mock PedidosClient pedidos;

    @Test
    void timeoutLuegoDeAplicarReintentaMismoComandoYConfirmaUnaSolaVez() {
        var pendiente = pendiente();
        var primerEnvio = envio(1);
        var segundoEnvio = envio(2);
        when(transacciones.reclamar(CLAVE, true))
                .thenReturn(new ComandoPendienteTransacciones.Reclamo(primerEnvio, pendiente))
                .thenReturn(new ComandoPendienteTransacciones.Reclamo(segundoEnvio, pendiente));
        when(transacciones.consultarEstado(CLAVE)).thenReturn(pendiente);
        when(transacciones.confirmar(segundoEnvio)).thenReturn(true);
        doThrow(new ExternalServiceUnavailableException("timeout ambiguo"))
                .doNothing().when(pedidos).enviarComando(101, TipoComandoPedido.ENTREGA, CLAVE, PAYLOAD);

        new ProcesadorComandosPedidos(transacciones, pedidos).enviarEnSolicitud(CLAVE);

        var claves = ArgumentCaptor.forClass(String.class);
        var payloads = ArgumentCaptor.forClass(String.class);
        verify(pedidos, times(2)).enviarComando(eq(101), eq(TipoComandoPedido.ENTREGA), claves.capture(), payloads.capture());
        assertThat(claves.getAllValues()).containsOnly(CLAVE);
        assertThat(payloads.getAllValues()).containsOnly(PAYLOAD);
        verify(transacciones).fallar(eq(primerEnvio), eq(true), eq(null), any());
        verify(transacciones, times(1)).confirmar(segundoEnvio);
    }

    @Test
    void workerRecuperaComandoPersistidoTrasReinicio() {
        var pendiente = pendiente();
        var envio = envio(1);
        when(transacciones.listos()).thenReturn(List.of(CLAVE));
        when(transacciones.reclamar(CLAVE, false))
                .thenReturn(new ComandoPendienteTransacciones.Reclamo(envio, pendiente));
        when(transacciones.confirmar(envio)).thenReturn(true);

        new ProcesadorComandosPedidos(transacciones, pedidos).recuperarPendientes();

        verify(pedidos).enviarComando(101, TipoComandoPedido.ENTREGA, CLAVE, PAYLOAD);
        verify(transacciones).confirmar(envio);
    }

    @Test
    void segundoWorkerNoEnviaCuandoElReclamoYaEstaTomado() {
        var enEnvio = pendiente();
        enEnvio.reclamar(Instant.now().plusSeconds(60));
        when(transacciones.listos()).thenReturn(List.of(CLAVE));
        when(transacciones.reclamar(CLAVE, false))
                .thenReturn(new ComandoPendienteTransacciones.Reclamo(null, enEnvio));

        new ProcesadorComandosPedidos(transacciones, pedidos).recuperarPendientes();

        verify(pedidos, never()).enviarComando(any(Integer.class), any(), any(), any());
        verify(transacciones, never()).confirmar(any());
    }

    @Test
    void rechazoPermanenteQuedaEnRevisionYNoSeReintentaEnLaSolicitud() {
        var revision = pendiente();
        revision.reclamar(Instant.now().plusSeconds(60));
        var rechazo = new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                "Pedido ya resuelto con otra clave.");
        revision.registrarFalla(null, 409, rechazo);
        var envio = envio(1);
        when(transacciones.reclamar(CLAVE, true))
                .thenReturn(new ComandoPendienteTransacciones.Reclamo(envio, revision));
        when(transacciones.consultarEstado(CLAVE)).thenReturn(revision);
        doThrow(new PedidosClient.RespuestaComandoException(false, 409, rechazo))
                .when(pedidos).enviarComando(101, TipoComandoPedido.ENTREGA, CLAVE, PAYLOAD);

        assertThatThrownBy(() -> new ProcesadorComandosPedidos(transacciones, pedidos).enviarEnSolicitud(CLAVE))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(transacciones).fallar(envio, false, 409, rechazo);
        verify(transacciones, never()).confirmar(any());
    }

    private static ComandoPendiente pendiente() {
        return new ComandoPendiente(10, 4, 101, TipoComandoPedido.ENTREGA, PAYLOAD, "corr-10",
                Instant.now().minusSeconds(1));
    }

    private static Envio envio(int numero) {
        return new Envio(CLAVE, 101, TipoComandoPedido.ENTREGA, PAYLOAD, "corr-10", numero);
    }
}
