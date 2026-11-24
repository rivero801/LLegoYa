package backend.llegoya.pedidos.service;

import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PedidoWriterT18Test {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DireccionRepository direcciones = mock(DireccionRepository.class);
    private final EstadoRepository estados = mock(EstadoRepository.class);
    private final ComandoPedidoAplicadoRepository comandos = mock(ComandoPedidoAplicadoRepository.class);
    private final Map<Integer, ComandoPedidoAplicado> aplicados = new HashMap<>();
    private final PedidoWriter writer = new PedidoWriter(pedidos, direcciones, estados, comandos);

    @BeforeEach
    void configurarRepositorios() {
        when(pedidos.findWithLockByNroPedido(42)).thenAnswer(call -> Optional.of(pedidoActual));
        when(pedidos.save(any(Pedido.class))).thenAnswer(call -> call.getArgument(0));
        when(estados.findByNombreAndAmbito(anyString(), eq("PEDIDO")))
                .thenAnswer(call -> Optional.of(new Estado(call.getArgument(0), "PEDIDO")));
        when(comandos.findByCodParadaAndTipo(anyInt(), eq(ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO)))
                .thenAnswer(call -> Optional.ofNullable(aplicados.get(call.getArgument(0))));
        when(comandos.existsByCodParadaAndTipo(anyInt(), anyString())).thenAnswer(call -> {
            ComandoPedidoAplicado aplicado = aplicados.get(call.getArgument(0));
            return aplicado != null && aplicado.getTipo().equals(call.getArgument(1));
        });
        when(comandos.save(any(ComandoPedidoAplicado.class))).thenAnswer(call -> {
            ComandoPedidoAplicado comando = call.getArgument(0);
            aplicados.put(comando.getCodParada(), comando);
            return comando;
        });
    }

    private Pedido pedidoActual = pedidoEnRuta(0, 70);

    @Test
    void tresIntentosDeParadasDistintasDevuelvenPedidoYAlTerceroLoMarcanDevuelto() {
        var primero = writer.registrarIntentoFallido(42, request(501, 70, "Domicilio cerrado"), clave(501));
        assertThat(primero.estado()).isEqualTo("PENDIENTE");
        assertThat(primero.cantIntentosFallidos()).isEqualTo(1);
        assertThat(pedidoActual.getIdEntregaActual()).isNull();

        writer.iniciarRuta(42, 71);
        var segundo = writer.registrarIntentoFallido(42, request(502, 71, "Sin respuesta"), clave(502));
        assertThat(segundo.estado()).isEqualTo("PENDIENTE");
        assertThat(segundo.cantIntentosFallidos()).isEqualTo(2);

        writer.iniciarRuta(42, 72);
        var tercero = writer.registrarIntentoFallido(42, request(503, 72, "Dirección inexistente"), clave(503));
        var terceroDuplicado = writer.registrarIntentoFallido(
                42, request(503, 72, "Dirección inexistente"), clave(503));

        assertThat(tercero.nroPedido()).isEqualTo(42);
        assertThat(tercero.estado()).isEqualTo("DEVUELTO");
        assertThat(tercero.cantIntentosFallidos()).isEqualTo(3);
        assertThat(terceroDuplicado.estado()).isEqualTo("DEVUELTO");
        assertThat(terceroDuplicado.cantIntentosFallidos()).isEqualTo(3);
        assertThat(pedidoActual.getCantIntentosFallidos()).isEqualTo(3);
        assertThat(pedidoActual.getIdEntregaActual()).isNull();
        assertThat(pedidoActual.getHistoricos()).hasSize(6);
        assertThat(pedidoActual.getHistoricos().getLast().getEstado().getNombre()).isEqualTo("DEVUELTO");
        assertThat(pedidoActual.getHistoricos().stream().filter(h -> h.getFechaFin() == null)).hasSize(1);
        assertThat(aplicados).hasSize(3);
        verify(comandos, org.mockito.Mockito.times(3)).save(any(ComandoPedidoAplicado.class));
        verify(pedidos, org.mockito.Mockito.times(5)).save(any(Pedido.class));
    }

    @Test
    void reintentoDuplicadoNoIncrementaYDevuelveElEstadoVigente() {
        var request = request(501, 70, "Domicilio cerrado");
        writer.registrarIntentoFallido(42, request, clave(501));
        writer.iniciarRuta(42, 71);
        writer.registrarIntentoFallido(42, request(502, 71, "Sin respuesta"), clave(502));

        var duplicado = writer.registrarIntentoFallido(42, request, clave(501));

        assertThat(duplicado.estado()).isEqualTo("PENDIENTE");
        assertThat(duplicado.cantIntentosFallidos()).isEqualTo(2);
        assertThat(pedidoActual.getHistoricos()).hasSize(4);
        assertThat(aplicados).hasSize(2);
        verify(comandos, org.mockito.Mockito.times(2)).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void reintentoConMismaOperacionYMismoMotivoPeroFechaDistintaEsConflicto() {
        var original = request(501, 70, "Domicilio cerrado");
        writer.registrarIntentoFallido(42, original, clave(501));
        var reintento = new IntentoFallidoRequestDTO(70, 501, "Domicilio cerrado",
                original.fechaIntento().plusSeconds(4));

        assertThatThrownBy(() -> writer.registrarIntentoFallido(42, reintento, clave(501)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        assertThat(pedidoActual.getHistoricos()).hasSize(2);
        assertThat(aplicados).hasSize(1);
        verify(comandos, org.mockito.Mockito.times(1)).save(any(ComandoPedidoAplicado.class));
    }

    @Test
    void mismaParadaConContenidoDistintoDevuelve409SinModificarElPedido() {
        writer.registrarIntentoFallido(42, request(501, 70, "Domicilio cerrado"), clave(501));

        assertThatThrownBy(() -> writer.registrarIntentoFallido(
                42, request(501, 70, "Motivo distinto"), clave(501)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedidoActual.getCantIntentosFallidos()).isEqualTo(1);
        assertThat(pedidoActual.getHistoricos()).hasSize(2);
        assertThat(aplicados).hasSize(1);
    }

    @Test
    void rechazaFalloSiNoEstaEnRutaParaLaEntregaIndicada() {
        pedidoActual = pedidoConEstado("PENDIENTE", 1, null);

        assertThatThrownBy(() -> writer.registrarIntentoFallido(
                42, request(501, 70, "Domicilio cerrado"), clave(501)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedidoActual.getCantIntentosFallidos()).isEqualTo(1);
        assertThat(aplicados).isEmpty();
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDIENTE", "ENTREGADO", "DEVUELTO", "CANCELADO"})
    void rechazaIntentoNuevoEnEstadosIncompatibles(String estado) {
        pedidoActual = pedidoConEstado(estado, 1, null);

        assertThatThrownBy(() -> writer.registrarIntentoFallido(
                42, request(501, 70, "Domicilio cerrado"), clave(501)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(pedidoActual.getCantIntentosFallidos()).isEqualTo(1);
        assertThat(aplicados).isEmpty();
        verify(pedidos, never()).save(any(Pedido.class));
    }

    @Test
    void rechazaDatosIncompletosYClaveQueNoCorrespondeALaParada() {
        assertThatThrownBy(() -> writer.registrarIntentoFallido(42,
                new IntentoFallidoRequestDTO(70, 501, " ", Instant.now()), clave(501)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> writer.registrarIntentoFallido(42,
                request(501, 70, "Domicilio cerrado"), "otra-clave"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verify(pedidos, never()).save(any(Pedido.class));
        verify(comandos, never()).save(any(ComandoPedidoAplicado.class));
    }

    private IntentoFallidoRequestDTO request(int codParada, int idEntrega, String motivo) {
        return new IntentoFallidoRequestDTO(idEntrega, codParada, motivo,
                Instant.parse("2026-11-20T15:10:00.123456789Z"));
    }

    private String clave(int codParada) {
        return "parada-" + codParada + "-fallo";
    }

    private static Pedido pedidoEnRuta(int intentos, Integer idEntrega) {
        return pedidoConEstado("EN_RUTA", intentos, idEntrega);
    }

    private static Pedido pedidoConEstado(String estado, int intentos, Integer idEntrega) {
        Instant inicio = Instant.parse("2026-11-20T14:00:00Z");
        Direccion direccion = new Direccion("Calle Uno", 10, null, null, null,
                "Córdoba", "Córdoba", "5000", -31.4, -64.2);
        direccion.setIdDireccion(1);
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 2.0, 0.1, 10000.0,
                false, "token-seguro", inicio);
        pedido.setNroPedido(42);
        pedido.setCantIntentosFallidos(intentos);
        pedido.setIdEntregaActual(idEntrega);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado(estado, "PEDIDO"), inicio, null));
        return pedido;
    }
}
