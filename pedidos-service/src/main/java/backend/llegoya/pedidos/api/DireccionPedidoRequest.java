package backend.llegoya.pedidos.api;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(description = "Dirección postal y coordenadas opcionales del destino.")
public record DireccionPedidoRequest(
        @NotBlank @Size(max = 255) String calle,
        @NotNull @Positive Integer altura,
        @Size(max = 50) String piso,
        @Size(max = 50) String departamento,
        @Size(max = 100) String barrio,
        @NotBlank @Size(max = 100) String ciudad,
        @NotBlank @Size(max = 100) String provincia,
        @Size(max = 20) String codigoPostal,
        @DecimalMin("-90.0") @DecimalMax("90.0") Double latitud,
        @DecimalMin("-180.0") @DecimalMax("180.0") Double longitud
) {
}
