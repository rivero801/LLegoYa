package backend.llegoya.commons.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record IntentoFallidoRequestDTO(
        Integer idEntrega,
        Integer codParada,
        @NotBlank @Size(max = 1000) String motivo,
        Instant fechaIntento
) {
}
