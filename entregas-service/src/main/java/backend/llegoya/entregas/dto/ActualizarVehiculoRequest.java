package backend.llegoya.entregas.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ActualizarVehiculoRequest(
        @NotBlank String codMatricula,
        @NotNull Integer depositoId,
        @NotNull @Positive Double pesoMaximo,
        @NotNull @Positive Double volumenMaximo
) {}
