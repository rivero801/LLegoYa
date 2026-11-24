package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Entrega asociada a una parada, con su estado y vehículo asignado.")

public record EntregaAsociadaDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        Integer depositoId,
        String depositoNombre
) {}
