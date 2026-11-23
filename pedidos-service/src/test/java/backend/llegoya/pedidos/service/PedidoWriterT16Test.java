package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.api.ActualizarPedidoRequest;
import backend.llegoya.pedidos.api.DireccionPedidoRequest;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

class PedidoWriterT16Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DireccionRepository direcciones = mock(DireccionRepository.class);
    private final EstadoRepository estados = mock(EstadoRepository.class);
    private final ComandoPedidoAplicadoRepository comandos = mock(ComandoPedidoAplicadoRepository.class);
    private final PedidoWriter writer = new PedidoWriter(pedidos, direcciones, estados, comandos);

    @Test
    void modificaPedidoPendienteYConservaEstadoEHistorial() {
        Pedido pedido = pedido("PENDIENTE");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(direcciones.save(any(Direccion.class))).thenAnswer(call -> {
            Direccion direccion = call.getArgument(0);
            direccion.setIdDireccion(9);
            return direccion;
        });
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.actualizar(42, request());

        assertThat(response.nroPedido()).isEqualTo(42);
        assertThat(response.estado()).isEqualTo("PENDIENTE");
        assertThat(response.idDeposito()).isEqualTo(8);
        assertThat(response.destinatario()).isEqualTo("Lucía Gómez");
        assertThat(response.peso()).isEqualTo(3.5);
        assertThat(response.volumen()).isEqualTo(0.12);
        assertThat(response.valorDeclarado()).isEqualTo(25000.0);
        assertThat(response.esFragil()).isTrue();
        assertThat(response.direccionDestino().idDireccion()).isEqualTo(9);
        assertThat(pedido.getTokenSeguimiento()).isEqualTo("token-seguro");
        assertThat(pedido.getFechaCreacion()).isEqualTo(Instant.parse("2026-01-01T10:00:00Z"));
        assertThat(pedido.getCantIntentosFallidos()).isZero();
        assertThat(pedido.getHistoricos()).hasSize(1);
        assertThat(pedido.getEstadoActual().getNombre()).isEqualTo("PENDIENTE");
        verify(pedidos).findWithLockByNroPedido(42);
        verify(direcciones).save(any(Direccion.class));
        verify(pedidos).save(pedido);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO"})
    void rechazaEdicionSiElPedidoNoEstaPendienteSinPersistir(String estado) {
        Pedido pedido = pedido(estado);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.actualizar(42, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(business.getCode()).isEqualTo("TRANSICION_ESTADO_INVALIDA");
                });

        verify(direcciones, never()).save(any(Direccion.class));
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void cancelaPedidoPendienteCerrandoEstadoVigenteYAgregandoHistorial() {
        Pedido pedido = pedido("PENDIENTE");
        Estado cancelado = new Estado("CANCELADO", "PEDIDO");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(estados.findByNombreAndAmbito("CANCELADO", "PEDIDO")).thenReturn(Optional.of(cancelado));
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.cancelar(42);

        assertThat(response.estado()).isEqualTo("CANCELADO");
        assertThat(pedido.getHistoricos()).hasSize(2);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isNotNull();
        assertThat(pedido.getHistoricos().getLast().getFechaFin()).isNull();
        assertThat(pedido.getEstadoActual().getNombre()).isEqualTo("CANCELADO");
        verify(pedidos).save(pedido);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO"})
    void rechazaCancelacionSiElPedidoNoEstaPendienteSinCambiarHistorial(String estado) {
        Pedido pedido = pedido(estado);
        Instant finAnterior = pedido.getHistoricos().getFirst().getFechaFin();
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.cancelar(42))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(business.getCode()).isEqualTo("TRANSICION_ESTADO_INVALIDA");
                });

        assertThat(pedido.getHistoricos()).hasSize(1);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isEqualTo(finAnterior);
        verify(estados, never()).findByNombreAndAmbito("CANCELADO", "PEDIDO");
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void devuelve404SiNoExisteElPedidoParaEditarOCancelar() {
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> writer.actualizar(42, request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> writer.cancelar(42))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        verify(pedidos, never()).save(any(Pedido.class));
    }

    private Pedido pedido(String estado) {
        Instant inicio = Instant.parse("2026-01-01T10:00:00Z");
        Direccion direccion = new Direccion("Calle Uno", 10, null, null, null,
                "Córdoba", "Córdoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(1);
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 2.0, 0.1, 10000.0,
                false, "token-seguro", inicio);
        pedido.setNroPedido(42);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado(estado, "PEDIDO"), inicio, null));
        return pedido;
    }

    private ActualizarPedidoRequest request() {
        return new ActualizarPedidoRequest(8, "Lucía Gómez", 3.5, 0.12, 25000.0, true,
                new DireccionPedidoRequest("Av. Siempre Viva", 742, "2", "B", "Centro",
                        "Córdoba", "Córdoba", "5000", -31.41, -64.18));
    }
}
