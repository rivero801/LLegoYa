package backend.llegoya.pedidos.api;

import java.time.Instant;

public record HistorialEstadoPedidoResponse(
        String estado,
        Instant fechaInicio,
        Instant fechaFin
) {
}
