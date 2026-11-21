package backend.llegoya.commons.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;

public record ErrorResponseDTO(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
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
