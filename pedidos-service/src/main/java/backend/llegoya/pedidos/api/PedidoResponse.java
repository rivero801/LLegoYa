package backend.llegoya.pedidos.api;

import backend.llegoya.commons.dto.DireccionDTO;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "Representación completa de un pedido.")
public record PedidoResponse(
        Integer nroPedido,
        Integer idDeposito,
        String destinatario,
        Double peso,
        Double volumen,
        Double valorDeclarado,
        Boolean esFragil,
        String estado,
        DireccionDTO direccionDestino,
        Instant fechaCreacion,
        Integer cantIntentosFallidos
) {
}
