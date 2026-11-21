package backend.llegoya.commons.security;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.exception.ErrorCodes;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.oauth2.server.resource.BearerTokenErrors;

public final class SecurityErrors {
    private SecurityErrors() {}

    public static String correlationId(String header) {
        return header == null || header.isBlank() ? UUID.randomUUID().toString() : header.trim();
    }

    public static OAuth2AuthenticationException ambiguousBearer() {
        return new OAuth2AuthenticationException(BearerTokenErrors.invalidRequest("Transporte Bearer inválido"));
    }

    public static HttpStatus authenticationStatus(Exception failure) {
        if (failure instanceof OAuth2AuthenticationException exception
                && exception.getError() instanceof BearerTokenError bearer
                && "invalid_request".equals(bearer.getErrorCode())) {
            return bearer.getHttpStatus();
        }
        return HttpStatus.UNAUTHORIZED;
    }

    public static String challenge(HttpStatus status, Exception failure) {
        if (status == HttpStatus.BAD_REQUEST) {
            return "Bearer error=\"invalid_request\"";
        }
        if (status == HttpStatus.FORBIDDEN) {
            return "Bearer error=\"insufficient_scope\"";
        }
        return failure instanceof OAuth2AuthenticationException
                ? "Bearer error=\"invalid_token\"" : "Bearer";
    }

    public static ErrorResponseDTO response(HttpStatus status, String path, String correlation) {
        return switch (status) {
            case BAD_REQUEST -> ErrorResponseDTO.of(400, status.getReasonPhrase(),
                    ErrorCodes.SOLICITUD_INVALIDA, "Solicitud de autenticación inválida.", path, correlation);
            case UNAUTHORIZED -> ErrorResponseDTO.of(401, status.getReasonPhrase(),
                    ErrorCodes.NO_AUTENTICADO, "Se requiere un token de acceso válido.", path, correlation);
            case FORBIDDEN -> ErrorResponseDTO.of(403, status.getReasonPhrase(),
                    ErrorCodes.ACCESO_DENEGADO, "No tenés permiso para acceder a este recurso.", path, correlation);
            case NOT_FOUND -> ErrorResponseDTO.of(404, status.getReasonPhrase(),
                    ErrorCodes.RECURSO_NO_ENCONTRADO, "Recurso no encontrado.", path, correlation);
            default -> throw new IllegalArgumentException("Estado de seguridad no previsto");
        };
    }
}
