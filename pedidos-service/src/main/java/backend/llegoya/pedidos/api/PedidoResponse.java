package backend.llegoya.pedidos.api;

import backend.llegoya.commons.dto.DireccionDTO;

import java.time.Instant;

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
