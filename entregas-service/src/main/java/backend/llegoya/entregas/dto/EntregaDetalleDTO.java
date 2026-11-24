package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "Detalle de una entrega con sus paradas y estado vigente.")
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
