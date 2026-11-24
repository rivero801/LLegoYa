package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "Resumen de una entrega para listados.")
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
