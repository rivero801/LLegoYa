package backend.llegoya.entregas.dto;

public record ParadaConsultaDTO(
        Integer codParada,
        Integer orden,
        Integer nroPedido,
        Integer idDireccion,
        String estado,
        EntregaAsociadaDTO entrega
) {}
