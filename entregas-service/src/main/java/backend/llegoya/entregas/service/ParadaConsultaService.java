package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.repository.ParadaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ParadaConsultaService {
    private final ParadaRepository paradaRepository;
    private final ConsultaEntregaMapper mapper;

    public ParadaConsultaService(ParadaRepository paradaRepository, ConsultaEntregaMapper mapper) {
        this.paradaRepository = paradaRepository;
        this.mapper = mapper;
    }

    public List<ParadaConsultaDTO> listar(Integer entregaId, String estado, Integer nroPedido) {
        String filtroEstado = validarEstado(estado);
        return paradaRepository.findByFiltros(entregaId, filtroEstado, nroPedido)
                .stream().map(mapper::toParada).toList();
    }

    public ParadaConsultaDTO obtener(Integer id) {
        return paradaRepository.findById(id).map(mapper::toParada)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO,
                        "La parada " + id + " no existe."));
    }

    private static String validarEstado(String estado) {
        if (estado == null || estado.isBlank()) return null;
        try {
            return EstadoParada.valueOf(estado.trim().toUpperCase()).name();
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El estado de parada solicitado no es válido.");
        }
    }
}
