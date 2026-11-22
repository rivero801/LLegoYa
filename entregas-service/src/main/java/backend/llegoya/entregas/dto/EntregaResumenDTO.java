package backend.llegoya.entregas.dto;

import java.time.LocalDateTime;

public record EntregaResumenDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        Integer depositoId,
        String depositoNombre,
        Integer cantidadParadas,
        LocalDateTime fechaInicio,
        LocalDateTime fechaFin
) {}
