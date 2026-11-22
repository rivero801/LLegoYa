package backend.llegoya.entregas.dto;

import java.util.List;

public record EntregaRutaDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        Double distanciaMetros,
        Double duracionSegundos,
        List<ParadaRutaDTO> paradas
) {}
