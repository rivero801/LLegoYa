package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Ruta de una entrega con sus paradas ordenadas.")
public record EntregaRutaDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        Double distanciaMetros,
        Double duracionSegundos,
        List<ParadaRutaDTO> paradas
) {}
