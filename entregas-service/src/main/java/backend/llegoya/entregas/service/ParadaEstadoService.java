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
import backend.llegoya.entregas.pedidos.NotificadorEntregaExitosaPedidos;
import backend.llegoya.entregas.pedidos.NotificadorIntentoFallidoPedidos;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
@Transactional
public class ParadaEstadoService {
    private static final String AMBITO_PARADA = "PARADA";

    private final ParadaRepository paradaRepository;
    private final HistoricoEstadoEntregaRepository historicoEntregaRepository;
    private final EstadoRepository estadoRepository;
    private final NotificadorEntregaExitosaPedidos notificadorPedidos;
    private final ConsultaEntregaMapper consultaEntregaMapper;
    private final NotificadorIntentoFallidoPedidos notificadorIntentoFallidoPedidos;

    public ParadaEstadoService(ParadaRepository paradaRepository,
                               HistoricoEstadoEntregaRepository historicoEntregaRepository,
                               EstadoRepository estadoRepository,
                               NotificadorEntregaExitosaPedidos notificadorPedidos,
                               ConsultaEntregaMapper consultaEntregaMapper,
                               NotificadorIntentoFallidoPedidos notificadorIntentoFallidoPedidos) {
        this.paradaRepository = paradaRepository;
        this.historicoEntregaRepository = historicoEntregaRepository;
        this.estadoRepository = estadoRepository;
        this.notificadorPedidos = notificadorPedidos;
        this.consultaEntregaMapper = consultaEntregaMapper;
        this.notificadorIntentoFallidoPedidos = notificadorIntentoFallidoPedidos;
    }

    public ParadaConsultaDTO registrarEntrega(Integer codParada) {
        Parada parada = paradaRepository.findById(codParada)
                .orElseThrow(() -> new ResourceNotFoundException("La parada " + codParada + " no existe."));
        String estadoActual = parada.getEstado().getNombre();
        if (EstadoParada.ENTREGADA.name().equals(estadoActual)) {
            return consultaEntregaMapper.toParada(parada);
        }
        if (!EstadoParada.PENDIENTE.name().equals(estadoActual)) {
            throw transicionInvalida("La parada " + codParada + " ya fue resuelta.");
        }

        Integer idEntrega = parada.getEntrega().getIdEntrega();
        validarEntregaEnCurso(idEntrega);

        Estado entregada = estadoRepository.findByNombreAndAmbito(EstadoParada.ENTREGADA.name(), AMBITO_PARADA)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado ENTREGADA."));
        Instant fechaEntrega = Instant.now().truncatedTo(ChronoUnit.MICROS);
        notificadorPedidos.confirmarEntrega(parada.getNroPedido(), idEntrega, codParada, fechaEntrega);

        parada.setEstado(entregada);
        parada.setFechaResolucion(LocalDateTime.ofInstant(fechaEntrega, ZoneId.systemDefault()));
        return consultaEntregaMapper.toParada(paradaRepository.save(parada));
    }

    public ParadaConsultaDTO registrarFallo(Integer codParada, String motivo) {
        if (motivo == null || motivo.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El motivo del fallo es obligatorio.");
        }
        Parada parada = paradaRepository.findById(codParada)
                .orElseThrow(() -> new ResourceNotFoundException("La parada " + codParada + " no existe."));
        String estadoActual = parada.getEstado().getNombre();
        if (EstadoParada.FALLIDA.name().equals(estadoActual)) {
            return consultaEntregaMapper.toParada(parada);
        }
        if (!EstadoParada.PENDIENTE.name().equals(estadoActual)) {
            throw transicionInvalida("La parada " + codParada + " ya fue resuelta como " + estadoActual + ".");
        }
        Integer idEntrega = parada.getEntrega().getIdEntrega();
        validarEntregaEnCurso(idEntrega);
        Estado fallida = estadoRepository.findByNombreAndAmbito(EstadoParada.FALLIDA.name(), AMBITO_PARADA)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado FALLIDA."));
        Instant fechaIntento = Instant.now().truncatedTo(ChronoUnit.MICROS);
        notificadorIntentoFallidoPedidos.registrarIntentoFallido(parada.getNroPedido(), idEntrega,
                codParada, motivo, fechaIntento);
        parada.setEstado(fallida);
        parada.setMotivoFallo(motivo);
        parada.setFechaResolucion(LocalDateTime.ofInstant(fechaIntento, ZoneId.systemDefault()));
        return consultaEntregaMapper.toParada(paradaRepository.save(parada));
    }

    private void validarEntregaEnCurso(Integer idEntrega) {
        String estadoEntrega = historicoEntregaRepository.findByEntrega_IdEntregaAndFechaFinIsNull(idEntrega)
                .map(historico -> historico.getEstado().getNombre()).orElse(null);
        if (!EstadoEntrega.EN_CURSO.name().equals(estadoEntrega)) {
            throw transicionInvalida("Solo se puede resolver una parada de una entrega EN_CURSO.");
        }
    }

    private static BusinessException transicionInvalida(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }
}
