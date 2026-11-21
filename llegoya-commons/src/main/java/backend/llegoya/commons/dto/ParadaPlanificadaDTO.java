package backend.llegoya.commons.dto;

public record ParadaPlanificadaDTO(
        Integer codParada,
        Integer nroPedido,
        Integer orden,
        String estado,
        DireccionDTO direccionDestino
) {
}
