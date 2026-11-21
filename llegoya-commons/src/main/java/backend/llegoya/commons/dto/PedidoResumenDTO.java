package backend.llegoya.commons.dto;

public record PedidoResumenDTO(
        Integer nroPedido,
        Integer idDeposito,
        String estado,
        Double peso,
        Double volumen,
        Boolean esFragil,
        DireccionDTO direccionDestino
) {
}
