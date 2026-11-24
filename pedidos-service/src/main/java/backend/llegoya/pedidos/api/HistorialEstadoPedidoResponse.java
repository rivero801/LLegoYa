package backend.llegoya.pedidos.api;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "Período durante el cual el pedido permaneció en un estado.")
public record HistorialEstadoPedidoResponse(
        String estado,
        Instant fechaInicio,
        Instant fechaFin
) {
}
