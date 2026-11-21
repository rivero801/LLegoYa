package backend.llegoya.commons.exception;

import org.springframework.http.HttpStatus;

public class ExternalServiceUnavailableException extends BusinessException {

    public ExternalServiceUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE, message);
    }

    public ExternalServiceUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE, message, cause);
    }
}
