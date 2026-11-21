package backend.llegoya.commons.exception;

import org.springframework.http.HttpStatus;

public class UnprocessableEntityException extends BusinessException {

    public UnprocessableEntityException(String code, String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }

    public UnprocessableEntityException(String code, String message, Throwable cause) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, code, message, cause);
    }
}
