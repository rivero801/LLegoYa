package backend.llegoya.pedidos.api;

import java.time.Instant;

public record SeguimientoPedidoResponse(Integer nroPedido, String estado, Instant fechaCreacion) {
}
