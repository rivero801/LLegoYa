package backend.llegoya.pedidos.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Pedido creado y token privado para consultar su seguimiento.")
public record PedidoCreadoResponse(PedidoResponse pedido, String tokenSeguimiento) {
}
