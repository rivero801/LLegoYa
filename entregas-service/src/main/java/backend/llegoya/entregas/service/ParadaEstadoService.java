package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ParadaEstadoService {
    private static final String AMBITO_PARADA = "PARADA";
    private static final String AMBITO_ENTREGA = "ENTREGA";

    private final ParadaRepository paradaRepository;
    private final HistoricoEstadoEntregaRepository historicoEntregaRepository;
    private final EstadoRepository estadoRepository;

    public ParadaEstadoService(ParadaRepository paradaRepository,
                               HistoricoEstadoEntregaRepository historicoEntregaRepository,
                               EstadoRepository estadoRepository) {
        this.paradaRepository = paradaRepository;
        this.historicoEntregaRepository = historicoEntregaRepository;
        this.estadoRepository = estadoRepository;
    }

    public Parada registrarEntrega(Integer codParada) {
        return resolver(codParada, EstadoParada.ENTREGADA);
    }

    public Parada registrarFallo(Integer codParada, String motivo) {
        if (motivo == null || motivo.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El motivo del fallo es obligatorio.");
        }
        return resolver(codParada, EstadoParada.FALLIDA);
    }

    private Parada resolver(Integer codParada, EstadoParada destino) {
        Parada parada = paradaRepository.findById(codParada)
                .orElseThrow(() -> new ResourceNotFoundException("La parada " + codParada + " no existe."));
        if (!EstadoParada.PENDIENTE.name().equals(parada.getEstado().getNombre())) {
            throw transicionInvalida("La parada " + codParada + " ya fue resuelta.");
        }
        Integer idEntrega = parada.getEntrega().getIdEntrega();
        String estadoEntrega = historicoEntregaRepository.findByEntrega_IdEntregaAndFechaFinIsNull(idEntrega)
                .map(historico -> historico.getEstado().getNombre()).orElse(null);
        if (!EstadoEntrega.EN_CURSO.name().equals(estadoEntrega)) {
            throw transicionInvalida("Solo se puede resolver una parada de una entrega EN_CURSO.");
        }
        Estado estado = estadoRepository.findByNombreAndAmbito(destino.name(), AMBITO_PARADA)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado " + destino.name() + "."));
        parada.setEstado(estado);
        return paradaRepository.save(parada);
    }

    private static BusinessException transicionInvalida(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }
}
