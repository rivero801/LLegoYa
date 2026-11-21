package backend.llegoya.commons.dto;

import java.time.Instant;
import java.util.List;

public record EntregaPlanificadaResponseDTO(
        Integer idEntrega,
        Integer idDeposito,
        String codMatricula,
        String estado,
        Instant fechaPlanificacion,
        List<ParadaPlanificadaDTO> paradas
) {
}
