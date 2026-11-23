package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.entity.*;
import backend.llegoya.entregas.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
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
    EntregaEstadoService service;

    @BeforeEach void setUp() {
        service = new EntregaEstadoService(entregas, historicos, estados, paradas, vehiculos);
    }

    @Test void iniciaEntregaPlanificadaYRegistraFechasEstados() {
        Entrega entrega = entrega("PLANIFICADO", "DISPONIBLE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(estados.findByNombreAndAmbito("EN_CURSO", "ENTREGA"))
                .thenReturn(Optional.of(estado("EN_CURSO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("EN_VIAJE", "VEHICULO"))
                .thenReturn(Optional.of(estado("EN_VIAJE", "VEHICULO")));
        when(historicos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vehiculos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(entregas.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Entrega iniciada = service.iniciar(1);

        assertThat(iniciada.getFechaInicio()).isNotNull();
        assertThat(iniciada.getFechaFin()).isNull();
        assertThat(iniciada.getEstadoActual().getNombre()).isEqualTo("EN_CURSO");
        assertThat(iniciada.getVehiculo().getEstado().getNombre()).isEqualTo("EN_VIAJE");
    }

    @Test void noFinalizaEntregaConParadasPendientes() {
        Entrega entrega = entrega("EN_CURSO", "EN_VIAJE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(paradas.countByEntregaIdAndEstadoNombre(1, "PENDIENTE")).thenReturn(1L);

        assertThatThrownBy(() -> service.finalizar(1)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        verify(entregas, never()).save(any());
    }

    @Test void finalizaCuandoTodasLasParadasSonFinales() {
        Entrega entrega = entrega("EN_CURSO", "EN_VIAJE");
        when(entregas.findById(1)).thenReturn(Optional.of(entrega));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(1))
                .thenReturn(Optional.of(entrega.getHistoricos().getFirst()));
        when(paradas.countByEntregaIdAndEstadoNombre(1, "PENDIENTE")).thenReturn(0L);
        when(estados.findByNombreAndAmbito("FINALIZADO", "ENTREGA"))
                .thenReturn(Optional.of(estado("FINALIZADO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("DISPONIBLE", "VEHICULO"))
                .thenReturn(Optional.of(estado("DISPONIBLE", "VEHICULO")));
        when(historicos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vehiculos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(entregas.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Entrega finalizada = service.finalizar(1);

        assertThat(finalizada.getFechaFin()).isNotNull();
        assertThat(finalizada.getEstadoActual().getNombre()).isEqualTo("FINALIZADO");
        assertThat(finalizada.getVehiculo().getEstado().getNombre()).isEqualTo("DISPONIBLE");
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

    private static Entrega entrega(String estadoEntrega, String estadoVehiculo) {
        Vehiculo vehiculo = new Vehiculo("AA111BB", null, estado(estadoVehiculo, "VEHICULO"), 1200.0, 8.0);
        Entrega entrega = new Entrega(vehiculo, null, null);
        entrega.setIdEntrega(1);
        entrega.addHistorico(new HistoricoEstadoEntrega(entrega, estado(estadoEntrega, "ENTREGA"),
                LocalDateTime.now().minusMinutes(1), null));
        return entrega;
    }

    private static Estado estado(String nombre, String ambito) {
        return new Estado(nombre, ambito);
    }
}
