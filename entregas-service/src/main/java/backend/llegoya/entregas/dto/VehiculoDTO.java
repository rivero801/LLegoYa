package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Vehículo registrado, su depósito, estado y capacidades.")
public record VehiculoDTO(
        String codMatricula,
        Integer depositoId,
        String estado,
        Double pesoMaximo,
        Double volumenMaximo
) {}
