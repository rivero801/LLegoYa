package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.pedidos.NotificadorEntregaExitosaPedidos;
import backend.llegoya.entregas.pedidos.NotificadorIntentoFallidoPedidos;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ParadaEstadoServiceTest {
    @Mock ParadaRepository paradas;
    @Mock HistoricoEstadoEntregaRepository historicosEntrega;
    @Mock EstadoRepository estados;
    @Mock NotificadorEntregaExitosaPedidos notificadorPedidos;
    @Mock NotificadorIntentoFallidoPedidos notificadorFallidoPedidos;
    @Mock ConsultaEntregaMapper mapper;
    ParadaEstadoService service;

    @BeforeEach void setUp() {
        service = new ParadaEstadoService(paradas, historicosEntrega, estados, notificadorPedidos,
                mapper, notificadorFallidoPedidos);
    }

    @Test void registraEntregaExitosaDesdePendienteConEntregaEnCurso() {
        prepararParada("PENDIENTE", "EN_CURSO");
        when(estados.findByNombreAndAmbito("ENTREGADA", "PARADA"))
                .thenReturn(Optional.of(estado("ENTREGADA", "PARADA")));
        when(paradas.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toParada(any())).thenAnswer(inv -> dto(inv.getArgument(0)));

        var respuesta = service.registrarEntrega(10);

        assertThat(respuesta.estado()).isEqualTo("ENTREGADA");
        assertThat(respuesta.fechaResolucion()).isNotNull();
        verify(notificadorPedidos).confirmarEntrega(eq(101), eq(4), eq(10), any());
        verify(paradas).save(any());
    }

    @Test void registraFalloConMotivoObligatorio() {
        Parada parada = prepararParada("PENDIENTE", "EN_CURSO");
        when(estados.findByNombreAndAmbito("FALLIDA", "PARADA"))
                .thenReturn(Optional.of(estado("FALLIDA", "PARADA")));
        when(paradas.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toParada(any())).thenAnswer(inv -> dto(inv.getArgument(0)));

        var respuesta = service.registrarFallo(10, " destinatario ausente ");

        assertThat(respuesta.estado()).isEqualTo("FALLIDA");
        assertThat(respuesta.motivoFallo()).isEqualTo(" destinatario ausente ");
        assertThat(respuesta.fechaResolucion()).isNotNull();
        assertThat(parada.getMotivoFallo()).isEqualTo(" destinatario ausente ");
        verify(notificadorFallidoPedidos).registrarIntentoFallido(eq(101), eq(4), eq(10),
                eq(" destinatario ausente "), any());
        verify(paradas).save(parada);
    }

    @Test void motivoVacioEs400() {
        assertThatThrownBy(() -> service.registrarFallo(10, " ")).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(paradas);
        verifyNoInteractions(notificadorFallidoPedidos);
    }

    @Test void paradaInexistenteAlRegistrarFalloEs404() {
        when(paradas.findById(99)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.registrarFallo(99, "domicilio cerrado"))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(notificadorFallidoPedidos);
        verify(paradas, never()).save(any());
    }

    @Test void falloSoloSeRegistraSiEntregaEstaEnCurso() {
        prepararParada("PENDIENTE", "PLANIFICADO");

        assertThatThrownBy(() -> service.registrarFallo(10, "domicilio cerrado"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        verifyNoInteractions(notificadorFallidoPedidos);
        verify(paradas, never()).save(any());
    }

    @ParameterizedTest
    @CsvSource({"ENTREGADA,ENTREGADA", "ENTREGADA,FALLIDA", "FALLIDA,ENTREGADA", "FALLIDA,FALLIDA"})
    void estadosFinalesSonInmutables(String estadoActual, String intento) {
        Parada parada = prepararParada(estadoActual, "EN_CURSO");
        if ("FALLIDA".equals(estadoActual) && "FALLIDA".equals(intento)) {
            when(mapper.toParada(any())).thenReturn(dto(parada));
            assertThat(service.registrarFallo(10, "motivo").estado()).isEqualTo("FALLIDA");
        } else if ("ENTREGADA".equals(estadoActual) && "ENTREGADA".equals(intento)) {
            when(mapper.toParada(any())).thenReturn(dto(parada));
            assertThat(service.registrarEntrega(10).estado()).isEqualTo("ENTREGADA");
        } else if ("FALLIDA".equals(intento)) {
            assertThatThrownBy(() -> service.registrarFallo(10, "motivo"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        } else {
            assertThatThrownBy(() -> service.registrarEntrega(10)).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        }
        verify(paradas, never()).save(any());
        verifyNoInteractions(notificadorFallidoPedidos);
    }

    @Test void reintentoDeEntregaExitosaEsIdempotenteLocalmente() {
        Parada parada = prepararParada("ENTREGADA", "EN_CURSO");
        parada.setFechaResolucion(LocalDateTime.of(2026, 11, 23, 10, 30));
        when(mapper.toParada(parada)).thenReturn(dto(parada));

        var respuesta = service.registrarEntrega(10);

        assertThat(respuesta.estado()).isEqualTo("ENTREGADA");
        assertThat(respuesta.fechaResolucion()).isEqualTo(parada.getFechaResolucion());
        verifyNoInteractions(notificadorPedidos);
        verify(paradas, never()).save(any());
    }

    @Test void falloRemotoDejaLaParadaPendienteYSinPersistir() {
        Parada parada = prepararParada("PENDIENTE", "EN_CURSO");
        when(estados.findByNombreAndAmbito("ENTREGADA", "PARADA"))
                .thenReturn(Optional.of(estado("ENTREGADA", "PARADA")));
        doThrow(new ExternalServiceUnavailableException("pedidos-service no disponible"))
                .when(notificadorPedidos).confirmarEntrega(eq(101), eq(4), eq(10), any());

        assertThatThrownBy(() -> service.registrarEntrega(10))
                .isInstanceOf(ExternalServiceUnavailableException.class);

        assertThat(parada.getEstado().getNombre()).isEqualTo("PENDIENTE");
        assertThat(parada.getFechaResolucion()).isNull();
        verify(paradas, never()).save(any());
    }

    @Test void paradaEntregadaRechazaFalloSinNotificarPedido() {
        prepararParada("ENTREGADA", "EN_CURSO");

        assertThatThrownBy(() -> service.registrarFallo(10, "domicilio cerrado"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        verifyNoInteractions(notificadorFallidoPedidos);
        verify(paradas, never()).save(any());
    }

    @Test void falloRemotoDejaLaParadaPendiente() {
        Parada parada = prepararParada("PENDIENTE", "EN_CURSO");
        when(estados.findByNombreAndAmbito("FALLIDA", "PARADA"))
                .thenReturn(Optional.of(estado("FALLIDA", "PARADA")));
        doThrow(new ExternalServiceUnavailableException("pedidos-service no disponible"))
                .when(notificadorFallidoPedidos).registrarIntentoFallido(
                        eq(101), eq(4), eq(10), eq("domicilio cerrado"), any());

        assertThatThrownBy(() -> service.registrarFallo(10, "domicilio cerrado"))
                .isInstanceOf(ExternalServiceUnavailableException.class);

        assertThat(parada.getEstado().getNombre()).isEqualTo("PENDIENTE");
        assertThat(parada.getFechaResolucion()).isNull();
        assertThat(parada.getMotivoFallo()).isNull();
        verify(paradas, never()).save(any());
    }

    @Test void paradaFallidaRechazaEntregaSinNotificarPedido() {
        prepararParada("FALLIDA", "EN_CURSO");

        assertThatThrownBy(() -> service.registrarEntrega(10)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        verifyNoInteractions(notificadorPedidos);
        verify(paradas, never()).save(any());
    }

    @Test void paradaSoloSeResuelveSiEntregaEstaEnCurso() {
        prepararParada("PENDIENTE", "PLANIFICADO");
        assertThatThrownBy(() -> service.registrarEntrega(10)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        verify(paradas, never()).save(any());
    }

    @Test void paradaInexistenteEs404() {
        when(paradas.findById(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.registrarEntrega(99)).isInstanceOf(ResourceNotFoundException.class);
    }

    private Parada prepararParada(String estadoParada, String estadoEntrega) {
        Entrega entrega = new Entrega(null, null, null);
        entrega.setIdEntrega(4);
        Parada parada = new Parada(entrega, 101, 20, estado(estadoParada, "PARADA"), 1);
        parada.setCodParada(10);
        when(paradas.findById(10)).thenReturn(Optional.of(parada));
        if ("PENDIENTE".equals(estadoParada)) {
            when(historicosEntrega.findByEntrega_IdEntregaAndFechaFinIsNull(4))
                    .thenReturn(Optional.of(new HistoricoEstadoEntrega(entrega,
                            estado(estadoEntrega, "ENTREGA"), LocalDateTime.now(), null)));
        }
        return parada;
    }

    private static ParadaConsultaDTO dto(Parada parada) {
        return new ParadaConsultaDTO(parada.getCodParada(), parada.getOrden(), parada.getNroPedido(),
                parada.getIdDireccion(), parada.getEstado().getNombre(), parada.getFechaResolucion(),
                parada.getMotivoFallo(), null);
    }

    private static Estado estado(String nombre, String ambito) {
        return new Estado(nombre, ambito);
    }
}
