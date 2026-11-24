package backend.llegoya.entregas.service;

import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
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
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class ParadaEstadoService {
    private final ComandoPendienteTransacciones transacciones;
    private final ProcesadorComandosPedidos procesador;
    private final ParadaRepository paradasCompatibles;
    private final HistoricoEstadoEntregaRepository historicosCompatibles;
    private final EstadoRepository estadosCompatibles;
    private final NotificadorEntregaExitosaPedidos entregaCompatible;
    private final ConsultaEntregaMapper mapperCompatible;
    private final NotificadorIntentoFallidoPedidos falloCompatible;
    private final ParadaFalloTransaccionalService transaccionalCompatible;

    @org.springframework.beans.factory.annotation.Autowired
    ParadaEstadoService(ComandoPendienteTransacciones transacciones, ProcesadorComandosPedidos procesador) {
        this.transacciones = transacciones;
        this.procesador = procesador;
        this.paradasCompatibles = null;
        this.historicosCompatibles = null;
        this.estadosCompatibles = null;
        this.entregaCompatible = null;
        this.mapperCompatible = null;
        this.falloCompatible = null;
        this.transaccionalCompatible = null;
    }

    @Deprecated
    public ParadaEstadoService(ParadaRepository paradas, HistoricoEstadoEntregaRepository historicos,
                               EstadoRepository estados, NotificadorEntregaExitosaPedidos entrega,
                               ConsultaEntregaMapper mapper, NotificadorIntentoFallidoPedidos fallo,
                               ParadaFalloTransaccionalService transaccional) {
        this.transacciones = null;
        this.procesador = null;
        this.paradasCompatibles = paradas;
        this.historicosCompatibles = historicos;
        this.estadosCompatibles = estados;
        this.entregaCompatible = entrega;
        this.mapperCompatible = mapper;
        this.falloCompatible = fallo;
        this.transaccionalCompatible = transaccional;
    }

    public ParadaConsultaDTO registrarEntrega(Integer codParada) {
        if (paradasCompatibles != null) {
            return registrarEntregaCompatible(codParada);
        }
        return resolver(codParada, transacciones.prepararEntrega(codParada));
    }

    public ParadaConsultaDTO registrarFallo(Integer codParada, String motivo) {
        if (paradasCompatibles != null) {
            return registrarFalloCompatible(codParada, motivo);
        }
        return resolver(codParada, transacciones.prepararFallo(codParada, motivo));
    }

    private ParadaConsultaDTO resolver(int codParada, ComandoPendienteTransacciones.Resolucion preparada) {
        if (preparada.respuesta() != null) {
            return preparada.respuesta();
        }
        procesador.enviarEnSolicitud(preparada.clave());
        return transacciones.paradaConfirmada(codParada);
    }

    private ParadaConsultaDTO registrarEntregaCompatible(Integer codParada) {
        Parada parada = paradasCompatibles.findById(codParada)
                .orElseThrow(() -> new ResourceNotFoundException("La parada " + codParada + " no existe."));
        if (EstadoParada.ENTREGADA.name().equals(parada.getEstado().getNombre())) {
            return mapperCompatible.toParada(parada);
        }
        if (!EstadoParada.PENDIENTE.name().equals(parada.getEstado().getNombre())) {
            throw conflicto("La parada " + codParada + " ya fue resuelta.");
        }
        validarEnCurso(parada.getEntrega().getIdEntrega());
        Estado entregada = estadosCompatibles.findByNombreAndAmbito(EstadoParada.ENTREGADA.name(), "PARADA")
                .orElseThrow(() -> conflicto("No está configurado el estado ENTREGADA."));
        Instant fecha = Instant.now().truncatedTo(ChronoUnit.MICROS);
        entregaCompatible.confirmarEntrega(parada.getNroPedido(), parada.getEntrega().getIdEntrega(), codParada, fecha);
        parada.setEstado(entregada);
        parada.setFechaResolucion(LocalDateTime.ofInstant(fecha, ZoneId.systemDefault()));
        return mapperCompatible.toParada(paradasCompatibles.save(parada));
    }

    private ParadaConsultaDTO registrarFalloCompatible(Integer codParada, String motivo) {
        var preparada = transaccionalCompatible.preparar(codParada, motivo);
        if (preparada.yaConfirmada()) {
            return preparada.respuesta();
        }
        falloCompatible.registrarIntentoFallido(preparada.nroPedido(), preparada.idEntrega(), preparada.codParada(),
                preparada.motivo(), preparada.fechaIntento());
        return transaccionalCompatible.confirmar(preparada);
    }

    private void validarEnCurso(Integer entrega) {
        String estado = historicosCompatibles.findByEntrega_IdEntregaAndFechaFinIsNull(entrega)
                .map(h -> h.getEstado().getNombre()).orElse(null);
        if (!EstadoEntrega.EN_CURSO.name().equals(estado)) {
            throw conflicto("Solo se puede resolver una parada de una entrega EN_CURSO.");
        }
    }

    private static BusinessException conflicto(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }
}
