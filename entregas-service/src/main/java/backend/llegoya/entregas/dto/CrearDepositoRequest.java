package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Nombre y dirección del nuevo depósito.")
public record CrearDepositoRequest(
        @NotBlank String nombre,
        @NotNull @Valid DireccionRequest direccion
) {}
