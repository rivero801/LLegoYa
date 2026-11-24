package backend.llegoya.pedidos.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "Estado público de un pedido, sin datos personales.")
public record SeguimientoPedidoResponse(Integer nroPedido, String estado, Instant fechaCreacion) {
}
