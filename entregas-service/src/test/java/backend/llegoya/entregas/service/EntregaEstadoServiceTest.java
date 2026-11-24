package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ParadaRutaDTO;
import backend.llegoya.entregas.entity.*;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.pedidos.NotificadorInicioRutaPedidos;
import backend.llegoya.entregas.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EntregaEstadoServiceTest {
    @Mock EntregaRepository entregas;
    @Mock HistoricoEstadoEntregaRepository historicos;
    @Mock EstadoRepository estados;
    @Mock ParadaRepository paradas;
    @Mock VehiculoRepository vehiculos;
    @Mock ReservaActivaRepository reservas;
    @Mock NotificadorInicioRutaPedidos notificadorInicioRutaPedidos;
    EntregaEstadoService service;

    @BeforeEach void setUp() {
        service = new EntregaEstadoService(entregas, historicos, estados, paradas, vehiculos, reservas,
                new ConsultaEntregaMapper(), notificadorInicioRutaPedidos);
    }

    @Test void iniciaEntregaPlanificadaYRegistraFechasEstados() {
        Entrega entrega = entrega("PLANIFICADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        simularBloqueoVehiculo(entrega);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(estados.findByNombreAndAmbito("EN_CURSO", "ENTREGA"))
                .thenReturn(Optional.of(estado("EN_CURSO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("EN_VIAJE", "VEHICULO"))
                .thenReturn(Optional.of(estado("EN_VIAJE", "VEHICULO")));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(List.of(parada(101, 501)));
        when(historicos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vehiculos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(entregas.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Entrega iniciada = service.iniciar(1);

        assertThat(iniciada.getFechaInicio()).isNotNull();
        assertThat(iniciada.getFechaFin()).isNull();
        assertThat(iniciada.getEstadoActual().getNombre()).isEqualTo("EN_CURSO");
        assertThat(iniciada.getVehiculo().getEstado().getNombre()).isEqualTo("EN_VIAJE");
        verify(notificadorInicioRutaPedidos).iniciarRuta(101, 1, 501);
    }

    @Test void rechazaUnInicioTardioSiLaEntregaYaCerroDuranteLaNotificacion() {
        Entrega entrega = entrega("PLANIFICADO", "DISPONIBLE");
        Entrega finalizada = entrega("FINALIZADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        simularBloqueoVehiculo(entrega);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()), Optional.of(finalizada.getHistoricos().getFirst()));
        when(estados.findByNombreAndAmbito("EN_CURSO", "ENTREGA"))
                .thenReturn(Optional.of(estado("EN_CURSO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("EN_VIAJE", "VEHICULO"))
                .thenReturn(Optional.of(estado("EN_VIAJE", "VEHICULO")));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(List.of(parada(101, 501)));

        assertThatThrownBy(() -> service.iniciar(1)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(notificadorInicioRutaPedidos).iniciarRuta(101, 1, 501);
        verify(historicos, never()).save(any());
        verify(vehiculos, never()).save(any());
        verify(entregas, never()).save(any());
        verifyNoInteractions(reservas);
    }

    @Test void noFinalizaEntregaConParadasPendientes() {
        Entrega entrega = entrega("EN_CURSO", "EN_VIAJE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        simularBloqueoVehiculo(entrega);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(List.of(parada("PENDIENTE")));

        assertThatThrownBy(() -> service.finalizar(1)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(entrega.getFechaFin()).isNull();
        assertThat(entrega.getHistoricos()).hasSize(1);
        assertThat(entrega.getEstadoActual().getNombre()).isEqualTo("EN_CURSO");
        assertThat(entrega.getVehiculo().getEstado().getNombre()).isEqualTo("EN_VIAJE");
        verify(entregas, never()).save(any());
        verify(historicos, never()).save(any());
        verify(vehiculos, never()).save(any());
        verifyNoInteractions(reservas);
    }

    @Test void noIniciaEntregaPlanificadaSiSuVehiculoEstaEnMantenimiento() {
        Entrega planificada = entrega("PLANIFICADO", "EN_MANTENIMIENTO");
        when(entregas.findById(1)).thenReturn(Optional.of(planificada));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(planificada.getHistoricos().getFirst()));

        assertThatThrownBy(() -> service.iniciar(1)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(planificada.getFechaInicio()).isNull();
        assertThat(planificada.getHistoricos()).hasSize(1);
        assertThat(planificada.getEstadoActual().getNombre()).isEqualTo("PLANIFICADO");
        assertThat(planificada.getVehiculo().getEstado().getNombre()).isEqualTo("EN_MANTENIMIENTO");
        verify(historicos, never()).save(any());
        verify(vehiculos, never()).save(any());
        verify(entregas, never()).save(any());
    }

    @Test void noIniciaLaEntregaSiPedidosServiceRechazaUnPedido() {
        Entrega entrega = entrega("PLANIFICADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(estados.findByNombreAndAmbito("EN_CURSO", "ENTREGA"))
                .thenReturn(Optional.of(estado("EN_CURSO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("EN_VIAJE", "VEHICULO"))
                .thenReturn(Optional.of(estado("EN_VIAJE", "VEHICULO")));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(List.of(parada(101, 501)));
        doThrow(new BusinessException(HttpStatus.CONFLICT, "TRANSICION_ESTADO_INVALIDA", "Rechazado"))
                .when(notificadorInicioRutaPedidos).iniciarRuta(101, 1, 501);

        assertThatThrownBy(() -> service.iniciar(1)).isInstanceOf(BusinessException.class);

        assertThat(entrega.getEstadoActual().getNombre()).isEqualTo("PLANIFICADO");
        assertThat(entrega.getFechaInicio()).isNull();
        assertThat(entrega.getVehiculo().getEstado().getNombre()).isEqualTo("DISPONIBLE");
        verify(entregas, never()).save(any());
        verify(historicos, never()).save(any());
        verifyNoInteractions(vehiculos);
    }

    @Test void finalizaCuandoTodasLasParadasSonFinales() {
        Entrega entrega = entrega("EN_CURSO", "EN_VIAJE");
        HistoricoEstadoEntrega historicoEnCurso = entrega.getHistoricos().getFirst();
        Parada entregada = parada("ENTREGADA");
        entregada.setCodParada(501);
        entregada.setOrden(1);
        Parada fallida = parada("FALLIDA");
        fallida.setCodParada(502);
        fallida.setOrden(2);
        List<Parada> paradasFinales = List.of(entregada, fallida);
        paradasFinales.forEach(entrega::addParada);
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        simularBloqueoVehiculo(entrega);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1)).thenReturn(Optional.of(historicoEnCurso));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(paradasFinales);
        when(estados.findByNombreAndAmbito("FINALIZADO", "ENTREGA"))
                .thenReturn(Optional.of(estado("FINALIZADO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("DISPONIBLE", "VEHICULO"))
                .thenReturn(Optional.of(estado("DISPONIBLE", "VEHICULO")));
        when(historicos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vehiculos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(entregas.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var respuesta = service.cerrar(1, null);

        assertThat(respuesta.estado()).isEqualTo("FINALIZADO");
        assertThat(respuesta.matricula()).isEqualTo("AA111BB");
        assertThat(respuesta.paradas()).extracting(ParadaRutaDTO::estado)
                .containsExactly("ENTREGADA", "FALLIDA");
        assertThat(entrega.getFechaFin()).isNotNull();
        assertThat(entrega.getEstadoActual().getNombre()).isEqualTo("FINALIZADO");
        assertThat(entrega.getVehiculo().getEstado().getNombre()).isEqualTo("DISPONIBLE");
        assertThat(historicoEnCurso.getFechaFin()).isEqualTo(entrega.getFechaFin());
        assertThat(entrega.getHistoricos()).hasSize(2);
        assertThat(entrega.getHistoricos().get(1).getEstado().getNombre()).isEqualTo("FINALIZADO");
        assertThat(entrega.getHistoricos().get(1).getFechaInicio()).isEqualTo(entrega.getFechaFin());
        assertThat(entrega.getHistoricos().get(1).getFechaFin()).isNull();
        verify(historicos, times(2)).save(any());
        verify(vehiculos).save(entrega.getVehiculo());
        verify(reservas).liberarPorEntrega(1);
        verify(entregas).save(entrega);
    }

    @Test void finalizaEnviandoVehiculoAMantenimiento() {
        Entrega entrega = entrega("EN_CURSO", "EN_VIAJE");
        Parada paradaFinalizada = parada("ENTREGADA");
        paradaFinalizada.setNroPedido(101);
        paradaFinalizada.setIdDireccion(30);
        paradaFinalizada.setCodParada(501);
        paradaFinalizada.setOrden(1);
        entrega.addParada(paradaFinalizada);
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        simularBloqueoVehiculo(entrega);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(List.of(paradaFinalizada));
        when(estados.findByNombreAndAmbito("FINALIZADO", "ENTREGA"))
                .thenReturn(Optional.of(estado("FINALIZADO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("EN_MANTENIMIENTO", "VEHICULO"))
                .thenReturn(Optional.of(estado("EN_MANTENIMIENTO", "VEHICULO")));
        when(historicos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vehiculos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(entregas.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var response = service.cerrar(1, true);

        assertThat(response.estado()).isEqualTo("FINALIZADO");
        assertThat(response.matricula()).isEqualTo("AA111BB");
        assertThat(response.paradas()).extracting(ParadaRutaDTO::estado).containsExactly("ENTREGADA");
        assertThat(entrega.getVehiculo().getEstado().getNombre()).isEqualTo("EN_MANTENIMIENTO");
    }

    @Test void rechazaEntregaSinParadasYNoPersisteCambios() {
        Entrega entrega = entrega("EN_CURSO", "EN_VIAJE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        simularBloqueoVehiculo(entrega);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(1)).thenReturn(List.of());

        assertThatThrownBy(() -> service.finalizar(1)).isInstanceOf(BusinessException.class);
        assertThat(entrega.getFechaFin()).isNull();
        assertThat(entrega.getEstadoActual().getNombre()).isEqualTo("EN_CURSO");
        assertThat(entrega.getVehiculo().getEstado().getNombre()).isEqualTo("EN_VIAJE");
        verify(vehiculos, never()).save(any());
        verifyNoInteractions(reservas);
        verify(entregas, never()).save(any());
        verify(historicos, never()).save(any());
    }

    @Test void rechazaEntregaFinalizadaYVehiculoQueNoEstaEnViaje() {
        Entrega finalizada = entrega("FINALIZADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(finalizada));
        simularBloqueoVehiculo(finalizada);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(finalizada.getHistoricos().getFirst()));
        assertThatThrownBy(() -> service.finalizar(1)).isInstanceOf(BusinessException.class);
        verify(entregas, never()).save(any());

        Entrega inconsistent = entrega("EN_CURSO", "DISPONIBLE");
        when(entregas.findById(2)).thenReturn(Optional.of(inconsistent));
        simularBloqueoVehiculo(inconsistent);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(2))
                .thenReturn(Optional.of(inconsistent.getHistoricos().getFirst()));
        assertThatThrownBy(() -> service.finalizar(2)).isInstanceOf(BusinessException.class);
        verify(paradas, never()).findByEntrega_IdEntregaOrderByOrdenAsc(2);
        verify(entregas, never()).save(any());
    }

    @Test void rechazaEntregaSinVehiculoAsignadoSinPersistirCambios() {
        Entrega sinVehiculo = entrega("EN_CURSO", "EN_VIAJE");
        sinVehiculo.setVehiculo(null);
        when(entregas.findById(1)).thenReturn(Optional.of(sinVehiculo));

        assertThatThrownBy(() -> service.finalizar(1)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        assertThat(sinVehiculo.getFechaFin()).isNull();
        assertThat(sinVehiculo.getEstadoActual().getNombre()).isEqualTo("EN_CURSO");
        verifyNoInteractions(historicos, paradas, vehiculos);
        verify(entregas, never()).save(any());
    }

    @Test void rechazaEntregaInexistente() {
        when(entregas.findById(404)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.finalizar(404)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(vehiculos);
        verify(entregas, never()).save(any());
    }

    @Test void rechazaInicioRepetido() {
        Entrega enCurso = entrega("EN_CURSO", "EN_VIAJE");
        when(entregas.findById(1)).thenReturn(Optional.of(enCurso));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(enCurso.getHistoricos().getFirst()));
        assertThatThrownBy(() -> service.iniciar(1)).isInstanceOf(BusinessException.class);
    }

    @Test void rechazaCerrarEntregaQueNoFueIniciada() {
        Entrega planificada = entrega("PLANIFICADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(planificada));
        simularBloqueoVehiculo(planificada);
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(planificada.getHistoricos().getFirst()));
        assertThatThrownBy(() -> service.finalizar(1)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test void rechazaReinicioDeEntregaFinalizadaYEntregaInexistente() {
        Entrega finalizada = entrega("FINALIZADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(finalizada));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(finalizada.getHistoricos().getFirst()));
        assertThatThrownBy(() -> service.iniciar(1)).isInstanceOf(BusinessException.class);
        when(entregas.findById(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.iniciar(99)).isInstanceOf(ResourceNotFoundException.class);
    }

    private void simularBloqueoVehiculo(Entrega entrega) {
        Vehiculo vehiculo = entrega.getVehiculo();
        when(vehiculos.findWithLockByCodMatricula(vehiculo.getCodMatricula())).thenReturn(Optional.of(vehiculo));
    }

    private static Entrega entrega(String estadoEntrega, String estadoVehiculo) {
        Deposito deposito = new Deposito();
        deposito.setIdDeposito(7);
        deposito.setNombre("Central");
        Vehiculo vehiculo = new Vehiculo("AA111BB", deposito, estado(estadoVehiculo, "VEHICULO"), 1200.0, 8.0);
        Entrega entrega = new Entrega(vehiculo, null, null);
        entrega.setIdEntrega(1);
        entrega.addHistorico(new HistoricoEstadoEntrega(entrega, estado(estadoEntrega, "ENTREGA"),
                LocalDateTime.now().minusMinutes(1), null));
        return entrega;
    }

    private static Estado estado(String nombre, String ambito) {
        return new Estado(nombre, ambito);
    }

    private static Parada parada(String nombreEstado) {
        Parada parada = new Parada();
        parada.setEstado(estado(nombreEstado, "PARADA"));
        return parada;
    }

    private static Parada parada(Integer nroPedido, Integer codParada) {
        Parada parada = parada("PENDIENTE");
        parada.setNroPedido(nroPedido);
        parada.setCodParada(codParada);
        return parada;
    }
}
