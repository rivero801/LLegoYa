package backend.llegoya.commons.exception;

import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.CorrelationIdContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponseDTO> handleBusinessException(BusinessException ex,
                                                                    HttpServletRequest request) {
        HttpStatus status = ex.getStatus();
        if (status.is5xxServerError()) {
            log.error("Error de servicio [{} - {}]: {}", status.value(), ex.getCode(), ex.getMessage(), ex);
        } else {
            log.warn("Error de negocio [{} - {}]: {}", status.value(), ex.getCode(), ex.getMessage());
        }
        String safeMessage = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : status.getReasonPhrase();
        return buildResponse(status, ex.getCode(), safeMessage, request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponseDTO> handleValidationException(MethodArgumentNotValidException ex,
                                                                      HttpServletRequest request) {
        String details = ex.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("; "));
        if (details.isBlank()) {
            details = "Los datos enviados no cumplen con las validaciones requeridas.";
        }
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDACION_INVALIDA, details, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponseDTO> handleConstraintViolation(ConstraintViolationException ex,
                                                                      HttpServletRequest request) {
        String details = ex.getConstraintViolations().stream()
                .map(this::formatConstraintViolation)
                .collect(Collectors.joining("; "));
        if (details.isBlank()) {
            details = "Los parámetros enviados no cumplen con las validaciones requeridas.";
        }
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDACION_INVALIDA, details, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponseDTO> handleMissingParameter(MissingServletRequestParameterException ex,
                                                                   HttpServletRequest request) {
        log.warn("Parámetro obligatorio ausente en {}: {}", request.getRequestURI(), ex.getParameterName());
        String safeMessage = "Falta el parámetro obligatorio '" + ex.getParameterName() + "'.";
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA, safeMessage, request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponseDTO> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                               HttpServletRequest request) {
        log.warn("Tipo de parámetro inválido en {} para '{}': {}", request.getRequestURI(), ex.getName(), ex.getMessage());
        String safeMessage = "El parámetro '" + ex.getName() + "' tiene un formato inválido.";
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA, safeMessage, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponseDTO> handleUnreadableMessage(HttpMessageNotReadableException ex,
                                                                    HttpServletRequest request) {
        log.warn("Cuerpo de solicitud ilegible en {}: {}", request.getRequestURI(), ex.getMessage());
        return buildResponse(
                HttpStatus.BAD_REQUEST,
                ErrorCodes.SOLICITUD_INVALIDA,
                "El cuerpo de la solicitud JSON es inválido o tiene un formato incorrecto.",
                request
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponseDTO> handleIllegalArgument(IllegalArgumentException ex,
                                                                  HttpServletRequest request) {
        log.warn("Argumento inválido en {}: {}", request.getRequestURI(), ex.getMessage(), ex);
        return buildResponse(
                HttpStatus.BAD_REQUEST,
                ErrorCodes.SOLICITUD_INVALIDA,
                "La solicitud contiene argumentos inválidos.",
                request
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponseDTO> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex,
                                                                     HttpServletRequest request) {
        return buildResponse(
                HttpStatus.METHOD_NOT_ALLOWED,
                ErrorCodes.METODO_NO_PERMITIDO,
                "El método HTTP '" + ex.getMethod() + "' no está soportado para este recurso.",
                request
        );
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponseDTO> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
                                                                        HttpServletRequest request) {
        return buildResponse(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ErrorCodes.TIPO_CONTENIDO_NO_SOPORTADO,
                "El tipo de contenido de la solicitud no es soportado.",
                request
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponseDTO> handleUnexpectedException(Exception ex,
                                                                      HttpServletRequest request) {
        log.error("Error interno inesperado en {}: {}", request.getRequestURI(), ex.getMessage(), ex);
        return buildResponse(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCodes.ERROR_INTERNO_SERVIDOR,
                "Ocurrió un error interno inesperado al procesar la solicitud.",
                request
        );
    }

    static ResponseEntity<ErrorResponseDTO> buildResponse(HttpStatus status,
                                                          String code,
                                                          String message,
                                                          HttpServletRequest request) {
        String path = request.getQueryString() != null
                ? request.getRequestURI() + "?" + request.getQueryString()
                : request.getRequestURI();

        ErrorResponseDTO body = ErrorResponseDTO.of(
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                path,
                CorrelationIdContext.getCurrentOrGenerate()
        );
        return ResponseEntity.status(status).body(body);
    }

    private String formatFieldError(FieldError error) {
        return error.getField() + ": "
                + (error.getDefaultMessage() != null ? error.getDefaultMessage() : "valor inválido");
    }

    private String formatConstraintViolation(ConstraintViolation<?> violation) {
        String leafName = extractLeafPropertyName(violation.getPropertyPath());
        String msg = violation.getMessage() != null ? violation.getMessage() : "valor inválido";
        return leafName.isBlank() ? msg : leafName + ": " + msg;
    }

    private String extractLeafPropertyName(Path propertyPath) {
        if (propertyPath == null) {
            return "";
        }
        String leaf = "";
        for (Path.Node node : propertyPath) {
            if (node.getName() != null && !node.getName().isBlank()) {
                leaf = node.getName();
            }
        }
        return leaf;
    }
}
