package backend.llegoya.gateway;

import backend.llegoya.commons.dto.ErrorResponseDTO;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.security.SecurityErrors;
import backend.llegoya.commons.util.HeaderConstants;
import backend.llegoya.commons.util.PublicRequestPath;
import java.net.ConnectException;
import java.util.concurrent.TimeoutException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class GatewayErrorWebExceptionHandler implements WebExceptionHandler {
    private final JsonMapper mapper;

    GatewayErrorWebExceptionHandler(JsonMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(failure);
        }

        HttpStatus status = statusFor(failure);
        String correlationId = SecurityErrors.correlationId(
                exchange.getRequest().getHeaders().getFirst(HeaderConstants.CORRELATION_ID_HEADER));
        String path = PublicRequestPath.sanitize(exchange.getRequest().getPath().value(),
                exchange.getRequest().getPath().contextPath().value());
        String code = status == HttpStatus.SERVICE_UNAVAILABLE
                ? ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE
                : status == HttpStatus.NOT_FOUND ? ErrorCodes.RECURSO_NO_ENCONTRADO
                : ErrorCodes.ERROR_INTERNO_SERVIDOR;
        String message = status == HttpStatus.SERVICE_UNAVAILABLE
                ? "Un servicio necesario no está disponible temporalmente."
                : status == HttpStatus.NOT_FOUND ? "Recurso no encontrado."
                : "Ocurrió un error interno inesperado al procesar la solicitud.";
        var error = ErrorResponseDTO.of(status.value(), status.getReasonPhrase(), code, message, path, correlationId);

        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(HeaderConstants.CORRELATION_ID_HEADER, correlationId);
        byte[] body = mapper.writeValueAsBytes(error);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    private HttpStatus statusFor(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof TimeoutException) {
                return HttpStatus.SERVICE_UNAVAILABLE;
            }
        }
        if (failure instanceof ResponseStatusException responseStatusException) {
            HttpStatus status = HttpStatus.valueOf(responseStatusException.getStatusCode().value());
            return status.is5xxServerError() && status != HttpStatus.SERVICE_UNAVAILABLE
                    ? HttpStatus.INTERNAL_SERVER_ERROR : status;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }
}
