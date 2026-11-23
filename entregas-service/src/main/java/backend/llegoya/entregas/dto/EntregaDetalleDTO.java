package backend.llegoya.entregas.dto;

import java.time.LocalDateTime;
import java.util.List;

public record EntregaDetalleDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        Integer depositoId,
        String depositoNombre,
        LocalDateTime fechaInicio,
        LocalDateTime fechaFin,
        Double distanciaMetros,
        Double duracionSegundos,
        List<ParadaRutaDTO> paradas
) {}
