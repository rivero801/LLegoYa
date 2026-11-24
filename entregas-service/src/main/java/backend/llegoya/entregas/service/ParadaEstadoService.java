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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ParadaEstadoService {
    private static final String AMBITO_PARADA = "PARADA";

    private final ParadaRepository paradaRepository;
    private final HistoricoEstadoEntregaRepository historicoEntregaRepository;
    private final EstadoRepository estadoRepository;
    private final NotificadorEntregaExitosaPedidos notificadorPedidos;
    private final ConsultaEntregaMapper consultaEntregaMapper;
    private final NotificadorIntentoFallidoPedidos notificadorIntentoFallidoPedidos;
    private final ParadaFalloTransaccionalService paradaFalloTransaccionalService;

    public ParadaEstadoService(ParadaRepository paradaRepository,
                               HistoricoEstadoEntregaRepository historicoEntregaRepository,
                               EstadoRepository estadoRepository,
                               NotificadorEntregaExitosaPedidos notificadorPedidos,
                               ConsultaEntregaMapper consultaEntregaMapper,
                               NotificadorIntentoFallidoPedidos notificadorIntentoFallidoPedidos,
                               ParadaFalloTransaccionalService paradaFalloTransaccionalService) {
        this.paradaRepository = paradaRepository;
        this.historicoEntregaRepository = historicoEntregaRepository;
        this.estadoRepository = estadoRepository;
        this.notificadorPedidos = notificadorPedidos;
        this.consultaEntregaMapper = consultaEntregaMapper;
        this.notificadorIntentoFallidoPedidos = notificadorIntentoFallidoPedidos;
        this.paradaFalloTransaccionalService = paradaFalloTransaccionalService;
    }

    @Transactional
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

    /** La intención se confirma antes del HTTP y la transacción local final ocurre después del 2xx. */
    public ParadaConsultaDTO registrarFallo(Integer codParada, String motivo) {
        var preparacion = paradaFalloTransaccionalService.preparar(codParada, motivo);
        if (preparacion.yaConfirmada()) {
            return preparacion.respuesta();
        }
        notificadorIntentoFallidoPedidos.registrarIntentoFallido(preparacion.nroPedido(), preparacion.idEntrega(),
                preparacion.codParada(), preparacion.motivo(), preparacion.fechaIntento());
        return paradaFalloTransaccionalService.confirmar(preparacion);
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
