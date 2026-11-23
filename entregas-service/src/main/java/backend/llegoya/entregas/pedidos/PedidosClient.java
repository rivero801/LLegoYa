package backend.llegoya.entregas.pedidos;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.exception.BadRequestException;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.commons.security.TechnicalHttpClient;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente HTTP para consultar datos de pedidos en {@code pedidos-service}.
 * Implementa {@link ConsultorPedidos} para la validación de elegibilidad y capacidad en T28.
 */
@Component
public class PedidosClient implements ConsultorPedidos {

    private final RestClient restClient;

    @org.springframework.beans.factory.annotation.Autowired
    public PedidosClient(TechnicalHttpClient pedidosTechnicalClient) {
        this(pedidosTechnicalClient.restClient());
    }

    public PedidosClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public List<PedidoResumenDTO> consultarPorLote(List<Integer> pedidosIds) {
        if (pedidosIds == null || pedidosIds.isEmpty()) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "La lista de IDs de pedidos no puede estar vacía.");
        }

        String idsParam = pedidosIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));

        final List<PedidoResumenDTO> pedidos;
        try {
            pedidos = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/pedidos").queryParam("ids", idsParam).build())
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<PedidoResumenDTO>>() {});
        } catch (HttpStatusCodeException exception) {
            if (exception.getStatusCode().value() == 404) {
                throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                        "Uno o más pedidos no fueron encontrados en pedidos-service.");
            }
            if (exception.getStatusCode().value() == 400) {
                throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                        "Solicitud de consulta de pedidos rechazada por pedidos-service.");
            }
            throw servicioNoDisponible(exception);
        } catch (ResourceAccessException exception) {
            throw servicioNoDisponible(exception);
        } catch (RestClientException exception) {
            throw servicioNoDisponible(exception);
        }

        if (pedidos == null || pedidos.isEmpty()) {
            throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                    "No se encontraron pedidos en pedidos-service para los IDs solicitados.");
        }

        Set<Integer> encontrados = pedidos.stream()
                .map(PedidoResumenDTO::nroPedido)
                .collect(Collectors.toSet());
        List<Integer> faltantes = pedidosIds.stream()
                .filter(id -> !encontrados.contains(id))
                .toList();
        if (!faltantes.isEmpty()) {
            throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                    "No se encontraron todos los pedidos solicitados. Faltantes: " + faltantes + ".");
        }

        return pedidos;
    }

    private BusinessException servicioNoDisponible(Throwable cause) {
        return new ExternalServiceUnavailableException(
                "No se pudo consultar el lote de pedidos en pedidos-service: " + cause.getMessage(), cause);
    }
}
