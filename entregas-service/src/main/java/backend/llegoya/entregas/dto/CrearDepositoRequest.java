package backend.llegoya.entregas.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CrearDepositoRequest(
        @NotBlank String nombre,
        @NotNull @Valid DireccionRequest direccion
) {}
