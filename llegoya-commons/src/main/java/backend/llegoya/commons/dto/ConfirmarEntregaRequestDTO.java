package backend.llegoya.commons.dto;

import java.time.Instant;

public record ConfirmarEntregaRequestDTO(
        Integer idEntrega,
        Integer codParada,
        Instant fechaEntrega
) {
}
