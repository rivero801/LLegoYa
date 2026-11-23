package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.entregas.dto.EntregaDetalleDTO;
import backend.llegoya.entregas.dto.EntregaResumenDTO;
import backend.llegoya.entregas.dto.EntregaRutaDTO;
import backend.llegoya.entregas.dto.ParadaRutaDTO;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.repository.EntregaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class EntregaConsultaService {
    private final EntregaRepository entregaRepository;
    private final ConsultaEntregaMapper mapper;

    public EntregaConsultaService(EntregaRepository entregaRepository, ConsultaEntregaMapper mapper) {
        this.entregaRepository = entregaRepository;
        this.mapper = mapper;
    }

    public List<EntregaResumenDTO> listar(String estado, Integer depositoId, String matricula) {
        String estadoFiltro = validarEstado(estado);
        String matriculaFiltro = normalizar(matricula);
        return entregaRepository.findByFiltros(estadoFiltro, depositoId, matriculaFiltro)
                .stream().map(mapper::toResumen).toList();
    }

    public EntregaDetalleDTO obtener(Integer id) {
        var entrega = entregaRepository.findByIdWithParadasOrdenadas(id)
                .orElseThrow(() -> noEncontrada(id));
        return mapper.toDetalle(entrega);
    }

    public EntregaRutaDTO ruta(Integer id) {
        var entrega = entregaRepository.findByIdWithParadasOrdenadas(id)
                .orElseThrow(() -> noEncontrada(id));
        return mapper.toRuta(entrega);
    }

    public List<ParadaRutaDTO> paradas(Integer id) {
        return obtener(id).paradas();
    }

    private static String normalizar(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static String validarEstado(String estado) {
        String normalizado = normalizar(estado);
        if (normalizado == null) return null;
        try {
            return EstadoEntrega.valueOf(normalizado.toUpperCase()).name();
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El estado de entrega solicitado no es válido.");
        }
    }

    private static BusinessException noEncontrada(Integer id) {
        return new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO,
                "La entrega " + id + " no existe.");
    }
}
