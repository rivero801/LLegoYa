package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@Schema(description = "Dirección postal y coordenadas de un depósito.")
public record DireccionRequest(
        @NotBlank String calle,
        @NotNull @Positive Integer altura,
        String piso,
        String departamento,
        String barrio,
        @NotBlank String ciudad,
        @NotBlank String provincia,
        @NotBlank String codigoPostal,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitud,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitud
) {}
