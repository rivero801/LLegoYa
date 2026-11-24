package backend.llegoya.pedidos.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.entity.ComandoPedidoAplicado;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.DireccionRepository;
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

    private static final String CLAVE_INICIO = "parada-501-inicio-ruta";
    private static final String CLAVE_ENTREGA = "parada-501-entrega";
    private static final Instant INICIO_RUTA = Instant.parse("2026-11-20T14:00:00Z");
    private static final Instant FECHA_ENTREGA = Instant.parse("2026-11-20T14:35:00Z");

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DireccionRepository direcciones = mock(DireccionRepository.class);
    private final EstadoRepository estados = mock(EstadoRepository.class);
    private final ComandoPedidoAplicadoRepository comandos = mock(ComandoPedidoAplicadoRepository.class);
    private final PedidoWriter writer = new PedidoWriter(pedidos, direcciones, estados, comandos);

    @Test
    void iniciaRutaYRegistraElComandoConLaParada() {
        Pedido pedido = pedido("PENDIENTE", INICIO_RUTA.minusSeconds(3600));
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(estados.findByNombreAndAmbito("EN_RUTA", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("EN_RUTA", "PEDIDO")));
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.iniciarRuta(42, 70, 501, CLAVE_INICIO);

        assertThat(response.estado()).isEqualTo("EN_RUTA");
        assertThat(pedido.getIdEntregaActual()).isEqualTo(70);
        assertThat(pedido.getHistoricos()).hasSize(2);
        verify(pedidos).save(pedido);
        verify(comandos).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void reintentoDeInicioConMismosDatosEsIdempotente() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        pedido.setIdEntregaActual(70);
        ComandoPedidoAplicado previo = comandoInicio(pedido, 501, 70, CLAVE_INICIO);
        when(comandos.findByCodParadaAndTipo(501, ComandoPedidoAplicado.TIPO_INICIO_RUTA))
                .thenReturn(Optional.of(previo));
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        var response = writer.iniciarRuta(42, 70, 501, CLAVE_INICIO);

        assertThat(response.estado()).isEqualTo("EN_RUTA");
        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(pedidos, never()).save(any(Pedido.class));
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void inicioConOtraCodParadaParaElMismoPedidoYEntregaEsConflicto() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        pedido.setIdEntregaActual(70);
        when(comandos.findByPedido_NroPedidoAndIdEntregaAndTipo(
                42, 70, ComandoPedidoAplicado.TIPO_INICIO_RUTA))
                .thenReturn(Optional.of(comandoInicio(pedido, 501, 70, CLAVE_INICIO)));

        assertThatThrownBy(() -> writer.iniciarRuta(42, 70, 502, "parada-502-inicio-ruta"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(pedidos, never()).findWithLockByNroPedido(42);
    }

    @Test
    void comandoInternoRechazaIdsYClaveInvalidosAntesDeConsultar() {
        assertThatThrownBy(() -> writer.iniciarRuta(42, 70, 501, "clave-incorrecta"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70, 0,
                FECHA_ENTREGA, CLAVE_ENTREGA))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        verify(pedidos, never()).findWithLockByNroPedido(42);
    }

    @Test
    void entregaRechazaCodParadaYaUsadaPorOtroPedido() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        pedido.setIdEntregaActual(70);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(comandos.existsByCodParadaAndTipo(501, ComandoPedidoAplicado.TIPO_ENTREGA)).thenReturn(true);

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70, 501, FECHA_ENTREGA, CLAVE_ENTREGA))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(pedidos, never()).save(any(Pedido.class));
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void unComandoDeInicioNoSeComparaComoIntentoFallido() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        ComandoPedidoAplicado inicio = comandoInicio(pedido, 501, 70, CLAVE_INICIO);

        assertThat(inicio.representaMismoComando(42, 70, CLAVE_INICIO, null, null)).isFalse();
    }

    @Test
    void inicioRechazaEstadoInvalidoYOtraEntrega() {
        Pedido cancelado = pedido("CANCELADO", INICIO_RUTA);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(cancelado));
        assertThatThrownBy(() -> writer.iniciarRuta(42, 70, 501, CLAVE_INICIO))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        Pedido otraEntrega = pedido("EN_RUTA", INICIO_RUTA);
        otraEntrega.setIdEntregaActual(71);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(otraEntrega));
        assertThatThrownBy(() -> writer.iniciarRuta(42, 70, 501, CLAVE_INICIO))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void confirmaEntregaYRegistraParadaClaveYFecha() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        pedido.setIdEntregaActual(70);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(comandos.findByCodParadaAndTipo(501, ComandoPedidoAplicado.TIPO_INICIO_RUTA))
                .thenReturn(Optional.of(comandoInicio(pedido, 501, 70, CLAVE_INICIO)));
        when(estados.findByNombreAndAmbito("ENTREGADO", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("ENTREGADO", "PEDIDO")));
        when(pedidos.save(pedido)).thenReturn(pedido);

        var response = writer.confirmarEntrega(42, 70, 501, FECHA_ENTREGA, CLAVE_ENTREGA);

        assertThat(response.estado()).isEqualTo("ENTREGADO");
        assertThat(pedido.getHistoricos()).hasSize(2);
        assertThat(pedido.getHistoricos().getFirst().getFechaFin()).isEqualTo(FECHA_ENTREGA);
        assertThat(pedido.getHistoricos().getLast().getFechaInicio()).isEqualTo(FECHA_ENTREGA);
        verify(comandos).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void reintentoDeEntregaConMismosDatosEsIdempotente() {
        Pedido pedido = pedidoEntregado();
        ComandoPedidoAplicado previo = comandoEntrega(pedido, 501, 70, CLAVE_ENTREGA, FECHA_ENTREGA);
        when(comandos.findByPedido_NroPedidoAndTipo(42, ComandoPedidoAplicado.TIPO_ENTREGA))
                .thenReturn(Optional.of(previo));
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        var response = writer.confirmarEntrega(42, 70, 501, FECHA_ENTREGA, CLAVE_ENTREGA);

        assertThat(response.estado()).isEqualTo("ENTREGADO");
        assertThat(pedido.getHistoricos()).hasSize(2);
        verify(pedidos, never()).save(any(Pedido.class));
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void reintentoConOtraParadaEsConflictoPeroOtraFechaEsIdempotente() {
        Pedido pedido = pedidoEntregado();
        ComandoPedidoAplicado previo = comandoEntrega(pedido, 501, 70, CLAVE_ENTREGA, FECHA_ENTREGA);
        when(comandos.findByPedido_NroPedidoAndTipo(42, ComandoPedidoAplicado.TIPO_ENTREGA))
                .thenReturn(Optional.of(previo));
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70, 502,
                FECHA_ENTREGA, "parada-502-entrega"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        var reintento = writer.confirmarEntrega(42, 70, 501,
                FECHA_ENTREGA.plusSeconds(1), CLAVE_ENTREGA);
        assertThat(reintento.estado()).isEqualTo("ENTREGADO");
        assertThat(pedido.getHistoricos()).hasSize(2);
        verify(pedidos, never()).save(any(Pedido.class));
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void rechazaFechaAnteriorAlInicioDeRutaSinPersistir() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        pedido.setIdEntregaActual(70);
        when(pedidos.findWithLockByNroPedido(42)).thenReturn(Optional.of(pedido));
        when(comandos.findByCodParadaAndTipo(501, ComandoPedidoAplicado.TIPO_INICIO_RUTA))
                .thenReturn(Optional.of(comandoInicio(pedido, 501, 70, CLAVE_INICIO)));
        when(estados.findByNombreAndAmbito("ENTREGADO", "PEDIDO"))
                .thenReturn(Optional.of(new Estado("ENTREGADO", "PEDIDO")));

        assertThatThrownBy(() -> writer.confirmarEntrega(42, 70, 501,
                Instant.parse("2026-11-20T13:59:59Z"), CLAVE_ENTREGA))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        assertThat(pedido.getHistoricos()).hasSize(1);
        verify(pedidos, never()).save(any(Pedido.class));
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    private Pedido pedido(String estado, Instant fechaEstado) {
        Direccion direccion = new Direccion("Calle Uno", 10, null, null, null,
                "Cordoba", "Cordoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(1);
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 2.0, 0.1,
                10000.0, false, "token-seguro", fechaEstado.minusSeconds(3600));
        pedido.setNroPedido(42);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado(estado, "PEDIDO"), fechaEstado, null));
        return pedido;
    }

    private Pedido pedidoEntregado() {
        Pedido pedido = pedido("EN_RUTA", INICIO_RUTA);
        pedido.setIdEntregaActual(70);
        pedido.getHistoricos().getFirst().setFechaFin(FECHA_ENTREGA);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado("ENTREGADO", "PEDIDO"), FECHA_ENTREGA, null));
        return pedido;
    }

    private ComandoPedidoAplicado comandoInicio(Pedido pedido, Integer codParada, Integer idEntrega, String clave) {
        return new ComandoPedidoAplicado(ComandoPedidoAplicado.TIPO_INICIO_RUTA,
                codParada, pedido, idEntrega, clave, null, "EN_RUTA", INICIO_RUTA);
    }

    private ComandoPedidoAplicado comandoEntrega(Pedido pedido, Integer codParada, Integer idEntrega,
                                                 String clave, Instant fecha) {
        return new ComandoPedidoAplicado(ComandoPedidoAplicado.TIPO_ENTREGA,
                codParada, pedido, idEntrega, clave, fecha, "ENTREGADO", fecha);
    }
}
