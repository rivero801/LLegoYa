package backend.llegoya.entregas.dto;

import java.time.LocalDateTime;

public record ParadaConsultaDTO(
        Integer codParada,
        Integer orden,
        Integer nroPedido,
        Integer idDireccion,
        String estado,
        LocalDateTime fechaResolucion,
        String motivoFallo,
        EntregaAsociadaDTO entrega
) {}
