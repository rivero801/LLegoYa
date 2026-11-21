package backend.llegoya.commons.exception;

import java.util.Objects;

import org.springframework.http.HttpStatus;

public class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BusinessException(HttpStatus status, String code, String message) {
        super(message);
        this.status = Objects.requireNonNull(status, "status no puede ser nulo");
        this.code = normalizeCode(code, status);
    }

    public BusinessException(HttpStatus status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = Objects.requireNonNull(status, "status no puede ser nulo");
        this.code = normalizeCode(code, status);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    private static String normalizeCode(String code, HttpStatus status) {
        if (code == null || code.isBlank()) {
            return switch (status) {
                case BAD_REQUEST -> ErrorCodes.SOLICITUD_INVALIDA;
                case UNAUTHORIZED -> ErrorCodes.NO_AUTENTICADO;
                case FORBIDDEN -> ErrorCodes.ACCESO_DENEGADO;
                case NOT_FOUND -> ErrorCodes.RECURSO_NO_ENCONTRADO;
                case CONFLICT -> ErrorCodes.TRANSICION_ESTADO_INVALIDA;
                case SERVICE_UNAVAILABLE -> ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE;
                default -> ErrorCodes.ERROR_INTERNO_SERVIDOR;
            };
        }
        return code.trim();
    }
}
