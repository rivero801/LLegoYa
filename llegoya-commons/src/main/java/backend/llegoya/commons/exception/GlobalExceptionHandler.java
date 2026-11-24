package backend.llegoya.commons.exception;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.commons.util.PublicRequestPath;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final Pattern ORDER_ID = Pattern.compile("[0-9]{1,10}");
    private static final String INTERNAL_ERROR = "Ocurrió un error interno inesperado al procesar la solicitud.";
    private static final String RESOURCE_NOT_FOUND = "El recurso solicitado no existe.";
    private static final String INVALID_PARAMETERS = "Los parámetros enviados no cumplen con las validaciones requeridas.";

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponseDTO> handleBusinessException(BusinessException ex,
                                                                    HttpServletRequest request) {
        HttpStatus status = ex.getStatus();
        logFailure(status, ex);
        String safeMessage;
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            safeMessage = "Un servicio necesario no está disponible temporalmente.";
        } else if (status.is5xxServerError()) {
            safeMessage = INTERNAL_ERROR;
        } else {
            // Clients rely on public business details such as the IDs of missing orders.
            safeMessage = (ex.getMessage() != null && !ex.getMessage().isBlank())
                    ? ex.getMessage()
                    : status.getReasonPhrase();
        }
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

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponseDTO> handleMethodValidation(HandlerMethodValidationException ex,
                                                                    HttpServletRequest request) {
        if (ex.isForReturnValue()) {
            return handleUnexpectedException(ex, request);
        }
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDACION_INVALIDA, INVALID_PARAMETERS, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponseDTO> handleConstraintViolation(ConstraintViolationException ex,
                                                                      HttpServletRequest request) {
        if (ex.getConstraintViolations().stream()
                .anyMatch(violation -> isReturnValueViolation(violation.getPropertyPath()))) {
            return handleUnexpectedException(ex, request);
        }
        String details = ex.getConstraintViolations().stream()
                .map(this::formatConstraintViolation)
                .collect(Collectors.joining("; "));
        if (details.isBlank()) {
            details = INVALID_PARAMETERS;
        }
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDACION_INVALIDA, details, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponseDTO> handleMissingParameter(MissingServletRequestParameterException ex,
                                                                   HttpServletRequest request) {
        logFailure(HttpStatus.BAD_REQUEST, ex);
        String safeMessage = "Falta el parámetro obligatorio '" + ex.getParameterName() + "'.";
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA, safeMessage, request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponseDTO> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                               HttpServletRequest request) {
        logFailure(HttpStatus.BAD_REQUEST, ex);
        String safeMessage = "El parámetro '" + ex.getName() + "' tiene un formato inválido.";
        return buildResponse(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA, safeMessage, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponseDTO> handleUnreadableMessage(HttpMessageNotReadableException ex,
                                                                    HttpServletRequest request) {
        logFailure(HttpStatus.BAD_REQUEST, ex);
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
        logFailure(HttpStatus.BAD_REQUEST, ex);
        return buildResponse(
                HttpStatus.BAD_REQUEST,
                ErrorCodes.SOLICITUD_INVALIDA,
                "La solicitud contiene argumentos inválidos.",
                request
        );
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ErrorResponseDTO> handleRouteNotFound(HttpServletRequest request) {
        return buildResponse(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO, RESOURCE_NOT_FOUND, request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponseDTO> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex,
                                                                     HttpServletRequest request) {
        return buildResponse(
                HttpStatus.METHOD_NOT_ALLOWED,
                ErrorCodes.METODO_NO_PERMITIDO,
                "El método HTTP de la solicitud no está soportado para este recurso.",
                request,
                permittedHeaders(ex.getHeaders(), HttpHeaders.ALLOW)
        );
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponseDTO> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
                                                                        HttpServletRequest request) {
        return buildResponse(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ErrorCodes.TIPO_CONTENIDO_NO_SOPORTADO,
                "El tipo de contenido de la solicitud no es soportado.",
                request,
                permittedHeaders(ex.getHeaders(), HttpHeaders.ACCEPT, HttpHeaders.ACCEPT_PATCH)
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponseDTO> handleUnexpectedException(Exception ex,
                                                                      HttpServletRequest request) {
        if (ex instanceof ResponseStatusException statusException
                && statusException.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
            return handleRouteNotFound(request);
        }
        logFailure(HttpStatus.INTERNAL_SERVER_ERROR, ex);
        return buildResponse(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCodes.ERROR_INTERNO_SERVIDOR,
                INTERNAL_ERROR,
                request
        );
    }

    static ResponseEntity<ErrorResponseDTO> buildResponse(HttpStatus status,
                                                          String code,
                                                          String message,
                                                          HttpServletRequest request) {
        return buildResponse(status, code, message, request, HttpHeaders.EMPTY);
    }

    private static ResponseEntity<ErrorResponseDTO> buildResponse(HttpStatus status,
                                                                  String code,
                                                                  String message,
                                                                  HttpServletRequest request,
                                                                  HttpHeaders headers) {
        ErrorResponseDTO body = ErrorResponseDTO.of(
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                responsePath(request, code),
                CorrelationIdContext.getCurrentOrGenerate()
        );
        return ResponseEntity.status(status).headers(headers).body(body);
    }

    private static HttpHeaders permittedHeaders(HttpHeaders source, String... names) {
        HttpHeaders headers = new HttpHeaders();
        for (String name : names) {
            var values = source.get(name);
            if (values != null) {
                headers.addAll(name, values);
            }
        }
        return headers;
    }

    private static String responsePath(HttpServletRequest request, String code) {
        String path = request.getRequestURI();
        String trackingPrefix = request.getContextPath() + "/seguimiento/";
        if (!PublicRequestPath.sanitize(path, request.getContextPath()).equals(path)
                || request.getServletPath().startsWith("/seguimiento/")) {
            return trackingPrefix + "{token}";
        }
        String query = request.getQueryString();
        if (query == null || !"GET".equals(request.getMethod())
                || !path.equals(request.getContextPath() + "/pedidos")
                || !(ErrorCodes.PARAMETRO_IDS_INVALIDO.equals(code) || ErrorCodes.PEDIDOS_NO_ENCONTRADOS.equals(code))) {
            return path;
        }
        for (String parameter : query.split("&")) {
            if (parameter.startsWith("ids=")) {
                try {
                    String ids = URLDecoder.decode(parameter.substring("ids=".length()), StandardCharsets.UTF_8);
                    if (ids.isEmpty() || Arrays.stream(ids.split(",", -1))
                            .allMatch(id -> ORDER_ID.matcher(id).matches())) {
                        return path + "?ids=" + ids;
                    }
                } catch (IllegalArgumentException ignored) {
                    // A malformed encoding is unsafe to return.
                }
                return path;
            }
        }
        return path;
    }

    private static void logFailure(HttpStatus status, Exception exception) {
        String correlationId = CorrelationIdContext.getCurrentOrGenerate();
        // Preserve the wire identifier while avoiding arbitrary header values in logs.
        String logId = UUID_FORMAT.matcher(correlationId).matches() ? correlationId : fingerprint(correlationId);
        var event = status.is5xxServerError() ? log.atError() : log.atWarn();
        String detail = exception instanceof ExternalServiceUnavailableException
                ? exception.getMessage() : "";
        if (exception instanceof ExternalServiceUnavailableException) {
            event.log("Error HTTP [{}] exceptionType={} correlationId={} diagnostic={}",
                    status.value(), exception.getClass().getSimpleName(), logId, detail);
        } else {
            event.log("Error HTTP [{}] exceptionType={} correlationId={}",
                    status.value(), exception.getClass().getSimpleName(), logId);
        }
    }

    private static String fingerprint(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private String formatFieldError(FieldError error) {
        String field = error.getField();
        int indexedPart = field.indexOf('[');
        return (indexedPart < 0 ? field : field.substring(0, indexedPart)) + ": valor inválido";
    }

    private String formatConstraintViolation(ConstraintViolation<?> violation) {
        String leafName = extractLeafPropertyName(violation.getPropertyPath());
        return leafName.isBlank() ? "valor inválido" : leafName + ": valor inválido";
    }

    private static boolean isReturnValueViolation(Path path) {
        if (path != null) {
            for (Path.Node node : path) {
                if (node.getKind() == ElementKind.RETURN_VALUE) {
                    return true;
                }
            }
        }
        return false;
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
