package backend.llegoya.commons.dto;

import java.time.Instant;

public record IntentoFallidoRequestDTO(
        Integer idEntrega,
        Integer codParada,
        String motivo,
        Instant fechaIntento
) {
}
