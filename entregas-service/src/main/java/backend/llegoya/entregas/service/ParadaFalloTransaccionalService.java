package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import backend.llegoya.commons.dto.ConfirmarEntregaRequestDTO;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persiste la intención y el desenlace de T32 en transacciones locales cortas. */
@Service
public class ParadaFalloTransaccionalService {
    private static final String AMBITO_PARADA = "PARADA";

    private final ParadaRepository paradas;
    private final HistoricoEstadoEntregaRepository historicosEntrega;
    private final EstadoRepository estados;
    private final ConsultaEntregaMapper mapper;

    public ParadaFalloTransaccionalService(ParadaRepository paradas,
                                           HistoricoEstadoEntregaRepository historicosEntrega,
                                           EstadoRepository estados,
                                           ConsultaEntregaMapper mapper) {
        this.paradas = paradas;
        this.historicosEntrega = historicosEntrega;
        this.estados = estados;
        this.mapper = mapper;
    }

    /** Persiste motivo y fecha antes de iniciar la comunicación remota. */
    @Transactional
    public Preparacion preparar(Integer codParada, String motivo) {
        String motivoNormalizado = normalizarMotivo(motivo);
        Parada parada = buscarConBloqueo(codParada);
        String estado = parada.getEstado().getNombre();

        if (EstadoParada.FALLIDA.name().equals(estado)) {
            if (!Objects.equals(normalizarAlmacenado(parada.getMotivoFallo()), motivoNormalizado)) {
                throw conflicto("La parada ya fue registrada como FALLIDA con otro motivo.");
            }
            return Preparacion.confirmada(mapper.toParada(parada));
        }
        if (!EstadoParada.PENDIENTE.name().equals(estado)) {
            throw conflicto("La parada " + codParada + " ya fue resuelta como " + estado + ".");
        }

        Integer idEntrega = parada.getEntrega().getIdEntrega();
        validarEntregaEnCurso(idEntrega);

        Instant fechaIntento = parada.getFechaIntentoFallo();
        String motivoGuardado = parada.getMotivoIntentoFallo();
        if (fechaIntento == null && motivoGuardado == null) {
            fechaIntento = Instant.now().truncatedTo(ChronoUnit.MICROS);
            motivoGuardado = motivoNormalizado;
            parada.setMotivoIntentoFallo(motivoNormalizado);
            parada.setFechaIntentoFallo(fechaIntento);
            paradas.save(parada);
        } else if (fechaIntento == null || motivoGuardado == null) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.ERROR_INTERNO_SERVIDOR,
                    "La intención del fallo quedó incompleta para la parada " + codParada + ".");
        } else if (!Objects.equals(motivoGuardado, motivoNormalizado)) {
            throw conflicto("La parada ya tiene un intento pendiente con otro motivo.");
        }

        return new Preparacion(codParada, idEntrega, parada.getNroPedido(), motivoGuardado, fechaIntento, null);
    }

    /** Aplica el estado definitivo solo después del 2xx remoto. */
    @Transactional
    public ParadaConsultaDTO confirmar(Preparacion preparacion) {
        Parada parada = buscarConBloqueo(preparacion.codParada());
        String estado = parada.getEstado().getNombre();
        if (EstadoParada.FALLIDA.name().equals(estado)) {
            if (Objects.equals(normalizarAlmacenado(parada.getMotivoFallo()), preparacion.motivo())
                    && Objects.equals(parada.getFechaIntentoFallo(), preparacion.fechaIntento())) {
                return mapper.toParada(parada);
            }
            throw conflicto("La parada se confirmó con un comando distinto.");
        }
        if (!EstadoParada.PENDIENTE.name().equals(estado)) {
            throw conflicto("La parada ya fue resuelta como " + estado + ".");
        }
        validarEntregaEnCurso(parada.getEntrega().getIdEntrega());
        if (!Objects.equals(parada.getMotivoIntentoFallo(), preparacion.motivo())
                || !Objects.equals(parada.getFechaIntentoFallo(), preparacion.fechaIntento())) {
            throw conflicto("La intención persistida de la parada no coincide con la respuesta de Pedidos.");
        }

        Estado fallida = estados.findByNombreAndAmbito(EstadoParada.FALLIDA.name(), AMBITO_PARADA)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado FALLIDA."));
        parada.setEstado(fallida);
        parada.setMotivoFallo(preparacion.motivo());
        parada.setFechaResolucion(LocalDateTime.ofInstant(preparacion.fechaIntento(), ZoneId.systemDefault()));
        return mapper.toParada(paradas.save(parada));
    }

    /** Construye el payload de éxito antes de la llamada remota. El registro durable lo fija en la misma transacción. */
    @Transactional
    public PreparacionEntrega prepararEntrega(Integer codParada) {
        Parada parada = buscarConBloqueo(codParada);
        String estado = parada.getEstado().getNombre();
        if (EstadoParada.ENTREGADA.name().equals(estado)) {
            return new PreparacionEntrega(parada.getNroPedido(), null, mapper.toParada(parada));
        }
        if (!EstadoParada.PENDIENTE.name().equals(estado)) {
            throw conflicto("La parada " + codParada + " ya fue resuelta como " + estado + ".");
        }
        Integer idEntrega = parada.getEntrega().getIdEntrega();
        validarEntregaEnCurso(idEntrega);
        return new PreparacionEntrega(parada.getNroPedido(), new ConfirmarEntregaRequestDTO(idEntrega, codParada,
                Instant.now().truncatedTo(ChronoUnit.MICROS)), null);
    }

    @Transactional
    public ParadaConsultaDTO confirmarEntrega(ConfirmarEntregaRequestDTO preparacion) {
        Parada parada = buscarConBloqueo(preparacion.codParada());
        String estado = parada.getEstado().getNombre();
        if (EstadoParada.ENTREGADA.name().equals(estado)) {
            return mapper.toParada(parada);
        }
        if (!EstadoParada.PENDIENTE.name().equals(estado)) {
            throw conflicto("La parada " + preparacion.codParada() + " ya fue resuelta como " + estado + ".");
        }
        validarEntregaEnCurso(parada.getEntrega().getIdEntrega());
        Estado entregada = estados.findByNombreAndAmbito(EstadoParada.ENTREGADA.name(), AMBITO_PARADA)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado ENTREGADA."));
        parada.setEstado(entregada);
        parada.setFechaResolucion(LocalDateTime.ofInstant(preparacion.fechaEntrega(), ZoneId.systemDefault()));
        return mapper.toParada(paradas.save(parada));
    }

    @Transactional(readOnly = true)
    public ParadaConsultaDTO consultar(Integer codParada) {
        return mapper.toParada(paradas.findById(codParada)
                .orElseThrow(() -> new ResourceNotFoundException("La parada " + codParada + " no existe.")));
    }

    private Parada buscarConBloqueo(Integer codParada) {
        return paradas.findByIdForUpdate(codParada)
                .orElseThrow(() -> new ResourceNotFoundException("La parada " + codParada + " no existe."));
    }

    private void validarEntregaEnCurso(Integer idEntrega) {
        String estadoEntrega = historicosEntrega.findByEntrega_IdEntregaAndFechaFinIsNull(idEntrega)
                .map(historico -> historico.getEstado().getNombre()).orElse(null);
        if (!EstadoEntrega.EN_CURSO.name().equals(estadoEntrega)) {
            throw conflicto("Solo se puede resolver una parada de una entrega EN_CURSO.");
        }
    }

    private String normalizarMotivo(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El motivo del fallo es obligatorio.");
        }
        String normalizado = motivo.trim();
        if (normalizado.length() > 1000) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El motivo del fallo no puede superar los 1000 caracteres.");
        }
        return normalizado;
    }

    private String normalizarAlmacenado(String motivo) {
        return motivo == null ? null : motivo.trim();
    }

    private BusinessException conflicto(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }

    public record Preparacion(Integer codParada, Integer idEntrega, Integer nroPedido, String motivo,
                              Instant fechaIntento, ParadaConsultaDTO respuesta) {
        static Preparacion confirmada(ParadaConsultaDTO respuesta) {
            return new Preparacion(null, null, null, null, null, respuesta);
        }

        public boolean yaConfirmada() {
            return respuesta != null;
        }
    }

    public record PreparacionEntrega(Integer nroPedido, ConfirmarEntregaRequestDTO comando,
                                    ParadaConsultaDTO respuesta) {
    }
}
