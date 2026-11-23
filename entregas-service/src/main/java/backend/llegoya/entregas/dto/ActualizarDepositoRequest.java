package backend.llegoya.entregas.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ActualizarDepositoRequest(
        @NotBlank String nombre,
        @NotNull Boolean activo,
        @NotNull @Valid DireccionRequest direccion
) {}
