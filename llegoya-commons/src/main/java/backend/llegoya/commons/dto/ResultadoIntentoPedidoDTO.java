package backend.llegoya.commons.dto;

public record ResultadoIntentoPedidoDTO(
        Integer nroPedido,
        Integer cantIntentosFallidos,
        String estado
) {
}
