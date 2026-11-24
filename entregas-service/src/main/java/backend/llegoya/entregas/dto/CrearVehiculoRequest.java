package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "Matrícula, depósito y capacidades máximas del nuevo vehículo.")
public record CrearVehiculoRequest(
        @NotBlank String codMatricula,
        @NotNull Integer depositoId,
        @NotNull @Positive Double pesoMaximo,
        @NotNull @Positive Double volumenMaximo
) {}
