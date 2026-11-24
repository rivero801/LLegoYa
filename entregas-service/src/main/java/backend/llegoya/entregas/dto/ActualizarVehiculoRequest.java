package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "Datos editables de un vehículo.")
public record ActualizarVehiculoRequest(
        @NotBlank String codMatricula,
        @NotNull Integer depositoId,
        @NotNull @Positive Double pesoMaximo,
        @NotNull @Positive Double volumenMaximo
) {}
