package backend.llegoya.entregas.dto;

import java.util.List;

public record EntregaRutaDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        List<ParadaRutaDTO> paradas
) {}
