package backend.llegoya.pedidos.api;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Schema(description = "Datos editables para reemplazar un pedido pendiente.")
public record ActualizarPedidoRequest(
        @NotNull @Positive Integer idDeposito,
        @NotBlank @Size(max = 255) String destinatario,
        @NotNull @Positive Double peso,
        @NotNull @Positive Double volumen,
        @NotNull @PositiveOrZero Double valorDeclarado,
        @NotNull Boolean esFragil,
        @NotNull @Valid DireccionPedidoRequest direccionDestino
) {
}
