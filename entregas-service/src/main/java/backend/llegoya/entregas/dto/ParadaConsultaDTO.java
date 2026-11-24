package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "Datos de una parada y el resultado de su visita.")
public record ParadaConsultaDTO(
        Integer codParada,
        Integer orden,
        Integer nroPedido,
        Integer idDireccion,
        String estado,
        LocalDateTime fechaResolucion,
        String motivoFallo,
        EntregaAsociadaDTO entrega
) {}
