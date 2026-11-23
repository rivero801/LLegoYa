package backend.llegoya.entregas.pedidos;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.exception.BadRequestException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.commons.security.TechnicalHttpClient;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente HTTP para consultar datos de pedidos en {@code pedidos-service}.
 * Implementa {@link ConsultorPedidos} para la validación de elegibilidad y capacidad en T28.
 */
@Component
public class PedidosClient implements ConsultorPedidos {
    private static final String SERVICIO_NO_DISPONIBLE = "El servicio de pedidos no está disponible.";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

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
        if (pedidosIds == null || pedidosIds.isEmpty() || pedidosIds.stream().anyMatch(id -> id == null || id <= 0)
                || new HashSet<>(pedidosIds).size() != pedidosIds.size()) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "La lista de IDs de pedidos debe contener enteros positivos no repetidos.");
        }

        String idsParam = pedidosIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));

        final String respuesta;
        try {
            respuesta = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/pedidos").queryParam("ids", idsParam).build())
                    .retrieve()
                    .onStatus(status -> status.value() != 200, (request, response) -> {
                        if (response.getStatusCode().value() == 404) {
                            throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                                    "Uno o más pedidos no fueron encontrados en pedidos-service.");
                        }
                        throw servicioNoDisponible();
                    })
                    .body(String.class);
        } catch (ResourceAccessException exception) {
            throw servicioNoDisponible();
        } catch (RestClientException exception) {
            throw servicioNoDisponible();
        }
        return parsearRespuesta(respuesta, pedidosIds);
    }

    private List<PedidoResumenDTO> parsearRespuesta(String respuesta, List<Integer> solicitados) {
        try {
            JsonNode raiz = respuesta == null ? null : JSON.readTree(respuesta);
            if (raiz == null || !raiz.isArray() || raiz.size() != solicitados.size()) {
                throw servicioNoDisponible();
            }
            Set<Integer> esperados = Set.copyOf(solicitados);
            Set<Integer> recibidos = new HashSet<>();
            List<PedidoResumenDTO> pedidos = new ArrayList<>(solicitados.size());
            for (JsonNode nodo : raiz) {
                if (nodo == null || !nodo.isObject()) {
                    throw servicioNoDisponible();
                }
                JsonNode id = nodo.get("nroPedido");
                if (id == null || !id.isIntegralNumber() || !id.canConvertToInt()
                        || !recibidos.add(id.intValue()) || !esperados.contains(id.intValue())) {
                    throw servicioNoDisponible();
                }
                pedidos.add(JSON.treeToValue(nodo, PedidoResumenDTO.class));
            }
            if (!recibidos.equals(esperados)) {
                throw servicioNoDisponible();
            }
            return pedidos;
        } catch (JacksonException | IllegalArgumentException exception) {
            throw servicioNoDisponible();
        }
    }

    private ExternalServiceUnavailableException servicioNoDisponible() {
        return new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE);
    }
}
