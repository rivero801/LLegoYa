package backend.llegoya.pedidos.client;

import backend.llegoya.commons.dto.DepositoDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.security.TechnicalHttpClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class DepositoClient {

    private final RestClient restClient;

    public DepositoClient(TechnicalHttpClient entregasTechnicalClient) {
        this.restClient = entregasTechnicalClient.restClient();
    }

    public void validarActivo(Integer idDeposito) {
        final DepositoDTO deposito;
        try {
            deposito = restClient.get()
                    .uri("/depositos/{idDeposito}", idDeposito)
                    .retrieve()
                    .body(DepositoDTO.class);
        } catch (HttpStatusCodeException exception) {
            if (exception.getStatusCode().value() == 404) {
                throw new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO,
                        "El depósito " + idDeposito + " no existe.");
            }
            throw servicioNoDisponible(exception);
        } catch (ResourceAccessException exception) {
            throw servicioNoDisponible(exception);
        } catch (RestClientException exception) {
            throw servicioNoDisponible(exception);
        }

        if (deposito == null || !idDeposito.equals(deposito.idDeposito())) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                    ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE,
                    "Entregas devolvió una respuesta inválida al validar el depósito.");
        }
        if (!Boolean.TRUE.equals(deposito.activo())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCodes.DEPOSITO_INCOMPATIBLE,
                    "El depósito " + idDeposito + " está inactivo.");
        }
    }

    private BusinessException servicioNoDisponible(Throwable cause) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE,
                "No se pudo validar el depósito en entregas-service.", cause);
    }
}
