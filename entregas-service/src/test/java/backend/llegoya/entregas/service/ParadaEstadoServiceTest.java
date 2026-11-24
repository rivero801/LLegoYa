package backend.llegoya.entregas.service;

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
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParadaEstadoServiceTest {
    @Mock ParadaRepository paradas;
    @Mock HistoricoEstadoEntregaRepository historicosEntrega;
    @Mock EstadoRepository estados;
    @Mock NotificadorEntregaExitosaPedidos notificadorPedidos;
    @Mock NotificadorIntentoFallidoPedidos notificadorFallidoPedidos;
    @Mock ConsultaEntregaMapper mapper;
    @Mock ParadaFalloTransaccionalService transaccional;
    ParadaEstadoService service;

    @BeforeEach
    void setUp() {
        service = new ParadaEstadoService(paradas, historicosEntrega, estados, notificadorPedidos,
                mapper, notificadorFallidoPedidos, transaccional);
    }

    @Test
    void registraEntregaExitosaDesdePendienteConEntregaEnCurso() {
        Parada parada = parada("PENDIENTE");
        when(paradas.findById(10)).thenReturn(Optional.of(parada));
        when(historicosEntrega.findByEntrega_IdEntregaAndFechaFinIsNull(4))
                .thenReturn(Optional.of(historico("EN_CURSO")));
        when(estados.findByNombreAndAmbito("ENTREGADA", "PARADA"))
                .thenReturn(Optional.of(estado("ENTREGADA", "PARADA")));
        when(paradas.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toParada(any())).thenAnswer(inv -> dto(inv.getArgument(0)));

        var respuesta = service.registrarEntrega(10);

        assertThat(respuesta.estado()).isEqualTo("ENTREGADA");
        assertThat(respuesta.fechaResolucion()).isNotNull();
        verify(notificadorPedidos).confirmarEntrega(eq(101), eq(4), eq(10), any());
        verify(paradas).save(parada);
    }

    @Test
    void notificaFalloConLaIntencionPersistidaYConfirmaTrasElExitoRemoto() {
        Instant fecha = Instant.parse("2026-11-23T13:45:00.123456Z");
        var preparacion = new ParadaFalloTransaccionalService.Preparacion(
                10, 4, 101, "destinatario ausente", fecha, null);
        var respuesta = new ParadaConsultaDTO(10, 1, 101, 20, "FALLIDA", null,
                "destinatario ausente", null);
        when(transaccional.preparar(10, "  destinatario ausente  ")).thenReturn(preparacion);
        when(transaccional.confirmar(preparacion)).thenReturn(respuesta);

        assertThat(service.registrarFallo(10, "  destinatario ausente  ")).isSameAs(respuesta);

        verify(notificadorFallidoPedidos).registrarIntentoFallido(101, 4, 10, "destinatario ausente", fecha);
        verify(transaccional).confirmar(preparacion);
        verifyNoInteractions(paradas, historicosEntrega, estados);
    }

    @Test
    void siPedidosFallaNoConfirmaElEstadoLocal() {
        var preparacion = new ParadaFalloTransaccionalService.Preparacion(
                10, 4, 101, "domicilio cerrado", Instant.parse("2026-11-23T13:45:00Z"), null);
        when(transaccional.preparar(10, "domicilio cerrado")).thenReturn(preparacion);
        doThrow(new ExternalServiceUnavailableException("pedidos-service no disponible"))
                .when(notificadorFallidoPedidos).registrarIntentoFallido(101, 4, 10,
                        "domicilio cerrado", preparacion.fechaIntento());

        assertThatThrownBy(() -> service.registrarFallo(10, "domicilio cerrado"))
                .isInstanceOf(ExternalServiceUnavailableException.class);

        verify(transaccional, never()).confirmar(any());
    }

    @Test
    void falloConfirmadoEsIdempotenteSiRepiteElMismoMotivo() {
        var respuesta = new ParadaConsultaDTO(10, 1, 101, 20, "FALLIDA", LocalDateTime.now(),
                "domicilio cerrado", null);
        when(transaccional.preparar(10, "domicilio cerrado"))
                .thenReturn(ParadaFalloTransaccionalService.Preparacion.confirmada(respuesta));

        assertThat(service.registrarFallo(10, "domicilio cerrado")).isSameAs(respuesta);

        verifyNoInteractions(notificadorFallidoPedidos);
        verify(transaccional, never()).confirmar(any());
    }

    @Test
    void entregaInexistenteAlRegistrarExitoDevuelve404() {
        when(paradas.findById(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.registrarEntrega(99)).isInstanceOf(ResourceNotFoundException.class);
    }

    private static Parada parada(String estado) {
        Entrega entrega = new Entrega(null, null, null);
        entrega.setIdEntrega(4);
        Parada parada = new Parada(entrega, 101, 20, estado(estado, "PARADA"), 1);
        parada.setCodParada(10);
        return parada;
    }

    private static HistoricoEstadoEntrega historico(String estado) {
        return new HistoricoEstadoEntrega(null, estado(estado, "ENTREGA"), LocalDateTime.now(), null);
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
