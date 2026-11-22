package backend.llegoya.entregas.dto;

public record ParadaRutaDTO(
        Integer codParada,
        Integer orden,
        Integer nroPedido,
        Integer idDireccion,
        String estado
) {}
