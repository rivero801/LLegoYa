package backend.llegoya.commons.exception;

import org.springframework.http.HttpStatus;

public class ConflictException extends BusinessException {

    public ConflictException(String code, String message) {
        super(HttpStatus.CONFLICT, code, message);
    }

    public ConflictException(String code, String message, Throwable cause) {
        super(HttpStatus.CONFLICT, code, message, cause);
    }
}
