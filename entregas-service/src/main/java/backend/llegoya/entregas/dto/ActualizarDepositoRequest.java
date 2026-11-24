package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Datos para actualizar el nombre, actividad y dirección de un depósito.")
public record ActualizarDepositoRequest(
        @NotBlank String nombre,
        @NotNull Boolean activo,
        @NotNull @Valid DireccionRequest direccion
) {}
