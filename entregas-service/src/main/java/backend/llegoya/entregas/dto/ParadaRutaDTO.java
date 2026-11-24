package backend.llegoya.entregas.dto;

import java.time.LocalDateTime;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Parada de una ruta con posición y dirección.")
public record ParadaRutaDTO(
        Integer codParada,
        Integer orden,
        Integer nroPedido,
        Integer idDireccion,
        String estado,
        Double distanciaTramoMetros,
        Double duracionTramoSegundos,
        LocalDateTime fechaResolucion,
        String motivoFallo
) {}
