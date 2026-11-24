package backend.llegoya.entregas.routing;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Cliente del servicio OSRM (Open Source Routing Machine).
 *
 * <p>Usa el endpoint Trip para obtener simultáneamente el orden de visita, la distancia y la
 * duración. La ruta es abierta: comienza en el origen (depósito) y termina en cualquiera de los
 * destinos, sin exigir el regreso al punto de partida.</p>
 */
@Component
public class OsrmClient implements Ruteador {
    private static final String SERVICIO_NO_DISPONIBLE = "El servicio de rutas no está disponible.";

    private static final long[] REINTENTOS_MS = {250L, 500L};
    private static final Logger log = LoggerFactory.getLogger(OsrmClient.class);
    private final RestClient restClient;

    public OsrmClient(@Qualifier("osrmRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * Calcula una ruta sin regreso: el primer punto es el depósito y OSRM elige libremente el
     * destino final. Los índices devueltos corresponden a la posición original dentro de
     * {@code destinos}.
     */
    @Override
    public RutaPlanificada calcularRuta(PuntoRuta origen, List<PuntoRuta> destinos) {
        validarEntrada(origen, destinos);
        String coordenadas = coordenadas(origen, destinos);
        for (int intento = 0; ; intento++) {
            try {
                OsrmTripResponse respuesta = restClient.get()
                        .uri(uriBuilder -> uriBuilder.path("/trip/v1/driving/" + coordenadas)
                                .queryParam("roundtrip", false)
                                .queryParam("source", "first")
                                .queryParam("destination", "any")
                                .queryParam("overview", false)
                                .build())
                        .retrieve()
                        .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                            int codigo = response.getStatusCode().value();
                            if (esTransitoria(codigo)) {
                                log.warn("OSRM respondió HTTP {} en una condición transitoria.", codigo);
                                throw new RespuestaTransitoriaException();
                            }
                            log.error("OSRM respondió HTTP {}.", codigo);
                            throw noDisponible();
                        })
                        .body(OsrmTripResponse.class);
                return convertir(respuesta, destinos.size());
            } catch (ExternalServiceUnavailableException exception) {
                throw exception;
            } catch (RespuestaTransitoriaException | ResourceAccessException exception) {
                if (intento >= REINTENTOS_MS.length) throw noDisponible(exception);
                log.warn("Fallo transitorio al solicitar ruta a OSRM (intento {}).", intento + 1);
                esperarReintento(REINTENTOS_MS[intento]);
            } catch (RestClientException exception) {
                throw noDisponible(exception);
            }
        }
    }

    private boolean esTransitoria(int codigo) {
        return codigo == 429 || codigo == 500 || codigo == 502 || codigo == 503 || codigo == 504;
    }

    private void esperarReintento(long milisegundos) {
        try {
            Thread.sleep(milisegundos);
        } catch (InterruptedException interrupcion) {
            Thread.currentThread().interrupt();
            throw noDisponible(interrupcion);
        }
    }

    private void validarEntrada(PuntoRuta origen, List<PuntoRuta> destinos) {
        if (origen == null || destinos == null || destinos.isEmpty()) {
            throw new IllegalArgumentException("La ruta requiere un origen y al menos un destino.");
        }
        origen.validar();
        destinos.forEach(punto -> {
            if (punto == null) {
                throw new IllegalArgumentException("La ruta contiene un destino vacío.");
            }
            punto.validar();
        });
    }

    private String coordenadas(PuntoRuta origen, List<PuntoRuta> destinos) {
        return Stream.concat(Stream.of(origen), destinos.stream())
                .map(PuntoRuta::comoOsrm)
                .collect(Collectors.joining(";"));
    }

    private RutaPlanificada convertir(OsrmTripResponse respuesta, int cantidadDestinos) {
        if (respuesta == null) {
            throw respuestaIncompleta();
        }
        if (!"Ok".equals(respuesta.code())) {
            throw noDisponible("OSRM no pudo calcular la ruta solicitada.");
        }
        if (respuesta.trips() == null || respuesta.trips().size() != 1
                || respuesta.waypoints() == null
                || respuesta.waypoints().size() != cantidadDestinos + 1
                || respuesta.trips().getFirst() == null
                || respuesta.waypoints().stream().anyMatch(Objects::isNull)) {
            throw respuestaIncompleta();
        }

        OsrmTrip trip = respuesta.trips().getFirst();
        if (!esMedidaValida(trip.distance()) || !esMedidaValida(trip.duration())) {
            throw noDisponible("OSRM devolvió distancia o duración inválidas.");
        }
        if (respuesta.waypoints().getFirst().waypointIndex() == null
                || respuesta.waypoints().getFirst().waypointIndex() != 0) {
            throw noDisponible("OSRM no devolvió un origen válido para la ruta.");
        }

        List<WaypointConIndice> destinos = IntStream.range(1, respuesta.waypoints().size())
                .mapToObj(indiceOriginal -> new WaypointConIndice(indiceOriginal - 1,
                        respuesta.waypoints().get(indiceOriginal)))
                .toList();
        List<Integer> indices = destinos.stream()
                .map(destino -> destino.waypoint().waypointIndex())
                .toList();
        if (indices.contains(null) || !indices.stream().sorted().toList()
                .equals(IntStream.rangeClosed(1, cantidadDestinos).boxed().toList())) {
            throw noDisponible("OSRM no devolvió un orden completo de paradas.");
        }

        List<Integer> orden = destinos.stream()
                .sorted(Comparator.comparing(destino -> destino.waypoint().waypointIndex()))
                .map(WaypointConIndice::indiceOriginal)
                .toList();
        return new RutaPlanificada(orden, trip.distance(), trip.duration(), convertirTramos(trip, cantidadDestinos));
    }

    private List<RutaPlanificada.Tramo> convertirTramos(OsrmTrip trip, int cantidadDestinos) {
        if (trip.legs() == null) {
            return List.of();
        }
        if (trip.legs().size() != cantidadDestinos || trip.legs().stream().anyMatch(tramo ->
                tramo == null || !esMedidaValida(tramo.distance()) || !esMedidaValida(tramo.duration()))) {
            throw respuestaIncompleta();
        }
        return trip.legs().stream()
                .map(tramo -> new RutaPlanificada.Tramo(tramo.distance(), tramo.duration()))
                .toList();
    }

    private boolean esMedidaValida(Double medida) {
        return medida != null && Double.isFinite(medida) && medida >= 0;
    }

    private ExternalServiceUnavailableException respuestaIncompleta() {
        return noDisponible("OSRM devolvió una respuesta incompleta para la planificación.");
    }

    private ExternalServiceUnavailableException noDisponible() {
        return new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE);
    }

    private ExternalServiceUnavailableException noDisponible(String message) {
        return new ExternalServiceUnavailableException(message);
    }

    private ExternalServiceUnavailableException noDisponible(Throwable cause) {
        return new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, cause);
    }

    private static final class RespuestaTransitoriaException extends RuntimeException {}

    private record OsrmTripResponse(String code, List<OsrmTrip> trips, List<OsrmWaypoint> waypoints) {
    }

    private record OsrmTrip(Double distance, Double duration, List<OsrmLeg> legs) {
    }

    private record OsrmLeg(Double distance, Double duration) {
    }

    private record OsrmWaypoint(@JsonProperty("waypoint_index") Integer waypointIndex) {
    }

    private record WaypointConIndice(int indiceOriginal, OsrmWaypoint waypoint) {
    }
}
