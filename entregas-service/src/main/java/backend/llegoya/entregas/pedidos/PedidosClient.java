package backend.llegoya.entregas.pedidos;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.InicioRutaRequestDTO;
import backend.llegoya.commons.dto.ConfirmarEntregaRequestDTO;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.dto.ResultadoIntentoPedidoDTO;
import backend.llegoya.commons.exception.BadRequestException;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.commons.security.TechnicalHttpClient;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.ResourceAccessException;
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
public class PedidosClient implements ConsultorPedidos, NotificadorInicioRutaPedidos,
        NotificadorEntregaExitosaPedidos, NotificadorIntentoFallidoPedidos {
    private static final String SERVICIO_NO_DISPONIBLE = "El servicio de pedidos no está disponible.";
    private static final long[] REINTENTOS_MS = {300L, 600L};
    private static final Set<String> ESTADOS_PEDIDO = Set.of("PENDIENTE", "EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;

    @org.springframework.beans.factory.annotation.Autowired
    public PedidosClient(TechnicalHttpClient pedidosTechnicalClient,
                         @Qualifier("pedidosServiceCircuitBreaker") CircuitBreaker circuitBreaker) {
        this(pedidosTechnicalClient.restClient(), circuitBreaker);
    }

    public PedidosClient(RestClient restClient) {
        this(restClient, CircuitBreaker.ofDefaults("pedidos-service-test"));
    }

    public PedidosClient(RestClient restClient, CircuitBreaker circuitBreaker) {
        this.restClient = restClient;
        this.circuitBreaker = circuitBreaker;
    }

    /**
     * Envía exactamente el JSON que quedó registrado por Entregas. No reconstruye DTOs ni la clave
     * idempotente, porque ambos forman parte de la identidad del comando recuperable.
     */
    public void enviarComando(int nroPedido, TipoComandoPedido tipo, String clave, String payload) {
        try {
            ejecutarProtegido(() -> {
                restClient.patch()
                        .uri("/pedidos/{id}/" + tipo.endpoint(), nroPedido)
                        .header("X-Idempotency-Key", clave)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(payload)
                        .retrieve()
                        .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                            int estado = response.getStatusCode().value();
                            throw respuestaFallida(estado, nroPedido, tipo);
                        })
                        .toBodilessEntity();
                return null;
            });
        } catch (ResourceAccessException exception) {
            throw new RespuestaComandoException(true, null,
                    new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, exception));
        }
    }

    private RespuestaComandoException respuestaFallida(int estado, int nroPedido, TipoComandoPedido tipo) {
        boolean transitoria = estado == 502 || estado == 503 || estado == 504;
        BusinessException error = switch (estado) {
            case 404 -> new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                    "El pedido " + nroPedido + " no existe en pedidos-service.");
            case 409 -> new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                    "El pedido " + nroPedido + " no admite " + tipo.endpoint() + ".");
            case 400, 401, 403, 422, 500 -> new BusinessException(HttpStatus.valueOf(estado),
                    ErrorCodes.TRANSICION_ESTADO_INVALIDA, "Pedidos rechazó el comando " + tipo.endpoint() + ".");
            default -> new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE);
        };
        return new RespuestaComandoException(transitoria, estado, error);
    }

    public static class RespuestaComandoException extends RuntimeException {
        private final boolean transitoria;
        private final Integer estadoRemoto;
        private final BusinessException errorPublico;

        public RespuestaComandoException(boolean transitoria, Integer estadoRemoto, BusinessException errorPublico) {
            super(errorPublico);
            this.transitoria = transitoria;
            this.estadoRemoto = estadoRemoto;
            this.errorPublico = errorPublico;
        }

        public boolean transitoria() { return transitoria; }
        public Integer estadoRemoto() { return estadoRemoto; }
        public BusinessException errorPublico() { return errorPublico; }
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

        return ejecutarProtegido(() -> {
            final String respuesta;
            try {
                respuesta = restClient.get()
                        .uri(uriBuilder -> uriBuilder.path("/pedidos").queryParam("ids", idsParam).build())
                        .retrieve()
                        .onStatus(status -> status.value() != 200, (request, response) -> {
                            if (response.getStatusCode().value() == 404 && ausenciaConfirmada(response.getBody())) {
                                throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                                        "Uno o más pedidos no fueron encontrados en pedidos-service.");
                            }
                            throw servicioNoDisponible();
                        })
                        .body(String.class);
            } catch (RestClientException exception) {
                throw servicioNoDisponible();
            }
            return parsearRespuesta(respuesta, pedidosIds);
        });
    }

    @Override
    public void iniciarRuta(Integer nroPedido, Integer idEntrega, Integer codParada) {
        if (nroPedido == null || nroPedido <= 0 || idEntrega == null || idEntrega <= 0
                || codParada == null || codParada <= 0) {
            throw new BadRequestException(ErrorCodes.SOLICITUD_INVALIDA,
                    "El inicio de ruta requiere identificadores positivos de pedido, entrega y parada.");
        }
        ejecutarProtegido(() -> {
            try {
                restClient.patch()
                        .uri("/pedidos/{id}/inicio-ruta", nroPedido)
                        .header("X-Idempotency-Key", "parada-" + codParada + "-inicio-ruta")
                        .body(new InicioRutaRequestDTO(idEntrega, codParada))
                        .retrieve()
                        .onStatus(status -> status.value() == HttpStatus.CONFLICT.value(), (request, response) -> {
                            throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                                    "El pedido " + nroPedido + " no admite iniciar esta ruta.");
                        })
                        .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                            throw servicioNoDisponible();
                        })
                        .toBodilessEntity();
            } catch (RestClientException exception) {
                throw new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, exception);
            }
            return null;
        });
    }

    @Override
    public void confirmarEntrega(Integer nroPedido, Integer idEntrega, Integer codParada, Instant fechaEntrega) {
        if (nroPedido == null || nroPedido <= 0 || idEntrega == null || idEntrega <= 0
                || codParada == null || codParada <= 0 || fechaEntrega == null) {
            throw new BadRequestException(ErrorCodes.SOLICITUD_INVALIDA,
                    "La confirmación de entrega requiere identificadores positivos y fecha de entrega.");
        }
        ejecutarProtegido(() -> {
            try {
                restClient.patch()
                        .uri("/pedidos/{id}/entrega", nroPedido)
                        .header("X-Idempotency-Key", "parada-" + codParada + "-entrega")
                        .body(new ConfirmarEntregaRequestDTO(idEntrega, codParada, fechaEntrega))
                        .retrieve()
                        .onStatus(status -> status.value() == HttpStatus.CONFLICT.value(), (request, response) -> {
                            throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                                    "El pedido " + nroPedido + " no admite confirmar esta entrega.");
                        })
                        .onStatus(status -> status.value() == HttpStatus.NOT_FOUND.value(), (request, response) -> {
                            throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                                    "El pedido " + nroPedido + " no existe en pedidos-service.");
                        })
                        .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                            throw servicioNoDisponible();
                        })
                        .toBodilessEntity();
            } catch (RestClientException exception) {
                throw new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, exception);
            }
            return null;
        });
    }

    @Override
    public void registrarIntentoFallido(Integer nroPedido, Integer idEntrega, Integer codParada,
                                        String motivo, Instant fechaIntento) {
        if (nroPedido == null || nroPedido <= 0 || idEntrega == null || idEntrega <= 0
                || codParada == null || codParada <= 0 || motivo == null || motivo.isBlank()
                || fechaIntento == null) {
            throw new BadRequestException(ErrorCodes.SOLICITUD_INVALIDA,
                    "El intento fallido requiere identificadores positivos, motivo y fecha válidos.");
        }
        IntentoFallidoRequestDTO requestBody = new IntentoFallidoRequestDTO(idEntrega, codParada, motivo, fechaIntento);
        ejecutarProtegido(() -> {
            for (int intento = 0; ; intento++) {
                try {
                    restClient.patch()
                            .uri("/pedidos/{id}/intento-fallido", nroPedido)
                            .header("X-Idempotency-Key", "parada-" + codParada + "-fallo")
                            .body(requestBody)
                            .retrieve()
                            .onStatus(status -> status.value() == HttpStatus.CONFLICT.value(), (request, response) -> {
                                throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                                        "El pedido " + nroPedido + " no admite registrar este intento fallido.");
                            })
                            .onStatus(status -> status.value() == HttpStatus.NOT_FOUND.value(), (request, response) -> {
                                throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                                        "El pedido " + nroPedido + " no existe en pedidos-service.");
                            })
                            .onStatus(status -> esFallaTransitoria(status.value()), (request, response) -> {
                                throw new FallaTransitoriaPedidosException("Respuesta transitoria de pedidos-service.");
                            })
                            .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                                throw servicioNoDisponible();
                            })
                            .body(ResultadoIntentoPedidoDTO.class);
                    return null;
                } catch (FallaTransitoriaPedidosException | ResourceAccessException exception) {
                    if (intento >= REINTENTOS_MS.length) {
                        throw new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, exception);
                    }
                    try {
                        Thread.sleep(REINTENTOS_MS[intento]);
                    } catch (InterruptedException interrupcion) {
                        Thread.currentThread().interrupt();
                        throw new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, interrupcion);
                    }
                }
            }
        });
    }

    private boolean esFallaTransitoria(int status) {
        return status == 502 || status == 503 || status == 504;
    }

    private <T> T ejecutarProtegido(Supplier<T> llamada) {
        try {
            return circuitBreaker.executeSupplier(llamada);
        } catch (CallNotPermittedException exception) {
            throw new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, exception);
        }
    }

    private static class FallaTransitoriaPedidosException extends RestClientException {
        private FallaTransitoriaPedidosException(String message) {
            super(message);
        }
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
                int id = enteroPositivo(nodo.path("nroPedido"));
                if (!recibidos.add(id) || !esperados.contains(id)) {
                    throw servicioNoDisponible();
                }
                pedidos.add(parsearPedido(nodo, id));
            }
            return pedidos;
        } catch (JacksonException | IllegalArgumentException exception) {
            throw servicioNoDisponible();
        }
    }

    private boolean ausenciaConfirmada(InputStream cuerpo) {
        try {
            JsonNode error = JSON.readTree(cuerpo);
            if (error == null || !error.isObject()
                    || !error.path("status").isIntegralNumber()
                    || !error.path("status").canConvertToInt() || error.path("status").intValue() != 404
                    || !ErrorCodes.PEDIDOS_NO_ENCONTRADOS.equals(error.path("code").textValue())
                    || !textoNoVacio(error.path("timestamp")) || !textoNoVacio(error.path("error"))
                    || !textoNoVacio(error.path("message")) || !textoNoVacio(error.path("path"))
                    || !textoNoVacio(error.path("correlationId"))) {
                return false;
            }
            Instant.parse(error.path("timestamp").textValue());
            return true;
        } catch (JacksonException | DateTimeParseException exception) {
            return false;
        }
    }

    private PedidoResumenDTO parsearPedido(JsonNode nodo, int id) {
        int deposito = enteroPositivo(nodo.path("idDeposito"));
        JsonNode estado = nodo.path("estado");
        JsonNode fragil = nodo.path("esFragil");
        if (!estado.isTextual() || !ESTADOS_PEDIDO.contains(estado.textValue()) || !fragil.isBoolean()) {
            throw servicioNoDisponible();
        }
        return new PedidoResumenDTO(id, deposito, estado.textValue(),
                magnitud(nodo.path("peso")), magnitud(nodo.path("volumen")),
                fragil.booleanValue(), direccion(nodo.path("direccionDestino")));
    }

    private DireccionDTO direccion(JsonNode nodo) {
        if (!nodo.isObject()) {
            throw servicioNoDisponible();
        }
        return new DireccionDTO(enteroPositivo(nodo.path("idDireccion")),
                textoDireccion(nodo.path("calle"), 255, true), enteroPositivo(nodo.path("altura")),
                textoDireccion(nodo.path("piso"), 50, false), textoDireccion(nodo.path("departamento"), 50, false),
                textoDireccion(nodo.path("barrio"), 100, false), textoDireccion(nodo.path("ciudad"), 100, true),
                textoDireccion(nodo.path("provincia"), 100, true), textoDireccion(nodo.path("codigoPostal"), 20, false),
                coordenada(nodo.path("latitud"), 90), coordenada(nodo.path("longitud"), 180));
    }

    private int enteroPositivo(JsonNode nodo) {
        if (!nodo.isIntegralNumber() || !nodo.canConvertToInt() || nodo.intValue() <= 0) {
            throw servicioNoDisponible();
        }
        return nodo.intValue();
    }

    private double magnitud(JsonNode nodo) {
        if (!nodo.isNumber()) {
            throw servicioNoDisponible();
        }
        double valor = nodo.doubleValue();
        if (!Double.isFinite(valor) || valor <= 0) {
            throw servicioNoDisponible();
        }
        return valor;
    }

    private String textoDireccion(JsonNode nodo, int maximo, boolean requerido) {
        if (!requerido && (nodo.isNull() || nodo.isMissingNode())) {
            return null;
        }
        if (!nodo.isTextual() || nodo.textValue().length() > maximo || (requerido && !textoNoVacio(nodo))) {
            throw servicioNoDisponible();
        }
        return nodo.textValue();
    }

    private boolean textoNoVacio(JsonNode nodo) {
        return nodo.isTextual() && !nodo.textValue().isBlank();
    }

    private Double coordenada(JsonNode nodo, int limite) {
        if (nodo.isNull() || nodo.isMissingNode()) {
            return null;
        }
        if (!nodo.isNumber() || nodo.decimalValue().abs().compareTo(BigDecimal.valueOf(limite)) > 0) {
            throw servicioNoDisponible();
        }
        return nodo.doubleValue();
    }

    private ExternalServiceUnavailableException servicioNoDisponible() {
        return new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE);
    }
}
