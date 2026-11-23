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

class PedidoWriterT17Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DireccionRepository direcciones = mock(DireccionRepository.class);
    private final EstadoRepository estados = mock(EstadoRepository.class);
    private final ComandoPedidoAplicadoRepository comandos = mock(ComandoPedidoAplicadoRepository.class);
    private final PedidoWriter writer = new PedidoWriter(pedidos, direcciones, estados, comandos);

    @Test
    void iniciaRutaDesdePendienteYRegistraElHistorial() {
        Pedido pedido = pedido("PENDIENTE");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(estados.findByNombreAndAmbito("EN_RUTA", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("EN_RUTA", "PEDIDO")));
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.iniciarRuta(42, 70);

        assertThat(response.estado()).isEqualTo("EN_RUTA");
        assertThat(pedido.getIdEntregaActual()).isEqualTo(70);
        assertThat(pedido.getHistoricos()).hasSize(2);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isNotNull();
        assertThat(pedido.getHistoricos().getLast().getEstado().getNombre()).isEqualTo("EN_RUTA");
        assertThat(pedido.getHistoricos().getLast().getFechaFin()).isNull();
        verify(pedidos).save(pedido);
    }

    @Test
    void confirmaEntregaDesdeEnRutaYRegistraElHistorial() {
        Pedido pedido = pedido("EN_RUTA");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(estados.findByNombreAndAmbito("ENTREGADO", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("ENTREGADO", "PEDIDO")));
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.confirmarEntrega(42, 70);

        assertThat(response.estado()).isEqualTo("ENTREGADO");
        assertThat(pedido.getIdEntregaActual()).isEqualTo(70);
        assertThat(pedido.getHistoricos()).hasSize(2);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isNotNull();
        assertThat(pedido.getHistoricos().getLast().getEstado().getNombre()).isEqualTo("ENTREGADO");
        assertThat(pedido.getHistoricos().getLast().getFechaFin()).isNull();
        verify(pedidos).save(pedido);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO"})
    void iniciarRutaRechazaEstadosQueNoSeanPendiente(String estado) {
        Pedido pedido = pedido(estado);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        Integer idEntrega = "EN_RUTA".equals(estado) ? 71 : 70;
        assertThatThrownBy(() -> writer.iniciarRuta(42, idEntrega))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(estados, never()).findByNombreAndAmbito("EN_RUTA", "PEDIDO");
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDIENTE", "DEVUELTO", "CANCELADO"})
    void confirmarEntregaRechazaEstadosQueNoSeanEnRuta(String estado) {
        Pedido pedido = pedido(estado);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(estados, never()).findByNombreAndAmbito("ENTREGADO", "PEDIDO");
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void repetirInicioEnRutaNoDuplicaHistorial() {
        Pedido pedido = pedido("EN_RUTA");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThat(writer.iniciarRuta(42, 70).estado()).isEqualTo("EN_RUTA");

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void repetirConfirmacionEntregadoNoDuplicaHistorial() {
        Pedido pedido = pedido("ENTREGADO");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThat(writer.confirmarEntrega(42, 70).estado()).isEqualTo("ENTREGADO");

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void rechazaRepetirConfirmacionDesdeOtraEntrega() {
        Pedido pedido = pedido("ENTREGADO");
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 71))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void devuelve404SiElPedidoNoExiste() {
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> writer.iniciarRuta(42, 70))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void rechazaRepetirInicioDesdeOtraEntrega() {
        Pedido pedido = pedido("EN_RUTA");
        pedido.setIdEntregaActual(70);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.iniciarRuta(42, 71))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void rechazaConfirmarEntregaDesdeUnaEntregaDistinta() {
        Pedido pedido = pedido("EN_RUTA");
        pedido.setIdEntregaActual(70);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 71))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(estados, never()).findByNombreAndAmbito("ENTREGADO", "PEDIDO");
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void rechazaIdEntregaInvalido() {
        assertThatThrownBy(() -> writer.iniciarRuta(42, 0))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verify(pedidos, never()).findWithLockByNroPedido(42);
    }

    private Pedido pedido(String estado) {
        Instant inicio = Instant.parse("2026-01-01T10:00:00Z");
        Direccion direccion = new Direccion("Calle Uno", 10, null, null, null,
                "Córdoba", "Córdoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(1);
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 2.0, 0.1, 10000.0,
                false, "token-seguro", inicio);
        pedido.setNroPedido(42);
        if ("EN_RUTA".equals(estado) || "ENTREGADO".equals(estado)) {
            pedido.setIdEntregaActual(70);
        }
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado(estado, "PEDIDO"), inicio, null));
        return pedido;
    }
}
