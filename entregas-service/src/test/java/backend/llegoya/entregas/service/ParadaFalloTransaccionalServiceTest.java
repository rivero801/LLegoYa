package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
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
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParadaFalloTransaccionalServiceTest {
    @Mock ParadaRepository paradas;
    @Mock HistoricoEstadoEntregaRepository historicos;
    @Mock EstadoRepository estados;
    @Mock ConsultaEntregaMapper mapper;
    @Mock IntentoFallidoPendienteStore pendientes;

    private ParadaFalloTransaccionalService service;
    private Parada parada;

    @BeforeEach
    void setUp() {
        service = new ParadaFalloTransaccionalService(paradas, historicos, estados, mapper, pendientes);
        Entrega entrega = new Entrega(null, null, null);
        entrega.setIdEntrega(4);
        parada = new Parada(entrega, 101, 20, new Estado("PENDIENTE", "PARADA"), 1);
        parada.setCodParada(10);
    }

    @Test
    void conservaLaIntencionYLaFechaOriginalParaReintentosTrasFalloRemoto() {
        configurarLecturaPendiente();
        var primera = service.preparar(10, "  domicilio cerrado  ");

        assertThat(primera.motivo()).isEqualTo("domicilio cerrado");
        assertThat(primera.fechaIntento()).isNotNull();
        assertThat(parada.getEstado().getNombre()).isEqualTo("PENDIENTE");
        assertThat(parada.getMotivoIntentoFallo()).isEqualTo("domicilio cerrado");
        assertThat(parada.getFechaIntentoFallo()).isEqualTo(primera.fechaIntento());

        var reintento = service.preparar(10, "domicilio cerrado");

        assertThat(reintento.fechaIntento()).isEqualTo(primera.fechaIntento());
        assertThat(reintento.motivo()).isEqualTo(primera.motivo());
        verify(paradas).save(parada);
        verify(pendientes, org.mockito.Mockito.times(2)).guardar(primera);
    }

    @Test
    void contenidoDistintoParaLaMismaIntencionEs409() {
        configurarLecturaPendiente();
        service.preparar(10, "domicilio cerrado");

        assertThatThrownBy(() -> service.preparar(10, "destinatario ausente"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void validaExistenciaEstadoDeEntregaYLongitudDelMotivo() {
        when(paradas.findByIdForUpdate(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.preparar(99, "domicilio cerrado"))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThatThrownBy(() -> service.preparar(10, " "))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> service.preparar(10, "x".repeat(1001)))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(historicos, estados);
    }

    @Test
    void rechazaParadaPendienteSiLaEntregaNoEstaEnCurso() {
        when(paradas.findByIdForUpdate(10)).thenReturn(Optional.of(parada));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(4))
                .thenReturn(Optional.of(new HistoricoEstadoEntrega(parada.getEntrega(),
                        new Estado("PLANIFICADO", "ENTREGA"), LocalDateTime.now(), null)));

        assertThatThrownBy(() -> service.preparar(10, "domicilio cerrado"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        verify(paradas, never()).save(any());
    }

    @Test
    void noPermiteCambiarDesenlaceDeParadaYaEntregada() {
        parada.setEstado(new Estado("ENTREGADA", "PARADA"));
        when(paradas.findByIdForUpdate(10)).thenReturn(Optional.of(parada));

        assertThatThrownBy(() -> service.preparar(10, "domicilio cerrado"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        verifyNoInteractions(historicos, estados);
        verify(paradas, never()).save(any());
    }

    @Test
    void reintentoLocalDeParadaFallidaComparaMotivoNormalizado() {
        parada.setEstado(new Estado("FALLIDA", "PARADA"));
        parada.setMotivoFallo(" domicilio cerrado ");
        var respuesta = new ParadaConsultaDTO(10, 1, 101, 20, "FALLIDA", null,
                " domicilio cerrado ", null);
        when(paradas.findByIdForUpdate(10)).thenReturn(Optional.of(parada));
        when(mapper.toParada(parada)).thenReturn(respuesta);

        var reintento = service.preparar(10, "domicilio cerrado");

        assertThat(reintento.yaConfirmada()).isTrue();
        assertThat(reintento.respuesta()).isSameAs(respuesta);
        assertThatThrownBy(() -> service.preparar(10, "otro motivo"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        verify(paradas, never()).save(any());
    }

    @Test
    void confirmaLaParadaSoloConLaIntencionPersistida() {
        configurarLecturaPendiente();
        var preparacion = service.preparar(10, "domicilio cerrado");
        when(estados.findByNombreAndAmbito("FALLIDA", "PARADA"))
                .thenReturn(Optional.of(new Estado("FALLIDA", "PARADA")));
        when(mapper.toParada(parada)).thenAnswer(invocation -> new ParadaConsultaDTO(10, 1, 101, 20,
                "FALLIDA", parada.getFechaResolucion(), parada.getMotivoFallo(), null));

        var respuesta = service.confirmar(preparacion);

        assertThat(parada.getEstado().getNombre()).isEqualTo("FALLIDA");
        assertThat(parada.getMotivoFallo()).isEqualTo("domicilio cerrado");
        assertThat(parada.getFechaResolucion()).isNotNull();
        assertThat(parada.getFechaIntentoFallo()).isEqualTo(preparacion.fechaIntento());
        assertThat(respuesta.estado()).isEqualTo("FALLIDA");
    }

    @Test
    void noAceptaConfirmacionSiElPayloadYaNoCoincide() {
        configurarLecturaPendiente();
        var preparacion = service.preparar(10, "domicilio cerrado");
        clearInvocations(paradas);
        parada.setMotivoIntentoFallo("otro motivo");

        assertThatThrownBy(() -> service.confirmar(preparacion))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(parada.getEstado().getNombre()).isEqualTo("PENDIENTE");
        verify(paradas, never()).save(parada);
    }

    @Test
    void persistenciaLocalSeDivideEnMetodosTransaccionalesCortos() throws Exception {
        assertThat(ParadaFalloTransaccionalService.class
                .getMethod("preparar", Integer.class, String.class).getAnnotation(Transactional.class)).isNotNull();
        assertThat(ParadaFalloTransaccionalService.class
                .getMethod("confirmar", ParadaFalloTransaccionalService.Preparacion.class)
                .getAnnotation(Transactional.class)).isNotNull();
        assertThat(ParadaEstadoService.class.getMethod("registrarFallo", Integer.class, String.class)
                .getAnnotation(Transactional.class)).isNull();
    }

    private void configurarLecturaPendiente() {
        when(paradas.findByIdForUpdate(10)).thenReturn(Optional.of(parada));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(4))
                .thenReturn(Optional.of(new HistoricoEstadoEntrega(parada.getEntrega(),
                        new Estado("EN_CURSO", "ENTREGA"), LocalDateTime.now(), null)));
        when(paradas.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }
}
