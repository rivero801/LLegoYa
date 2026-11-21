package backend.llegoya.commons.dto;

import java.time.Instant;

public record ErrorResponseDTO(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        String correlationId
) {
    public static ErrorResponseDTO of(int status,
                                      String error,
                                      String code,
                                      String message,
                                      String path,
                                      String correlationId) {
        return new ErrorResponseDTO(
                Instant.now(),
                status,
                error,
                code,
                message,
                path,
                correlationId
        );
    }
}
