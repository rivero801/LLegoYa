package backend.llegoya.entregas.routing;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class OsrmClient {
    private final RestClient restClient;

    public OsrmClient(@Qualifier("osrmRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * Calcula una ruta sin regreso: el primer punto es el depósito y OSRM elige libremente el destino final.
     * Los índices devueltos corresponden a la posición original dentro de {@code destinos}.
     */
    public RutaPlanificada calcularRuta(PuntoRuta origen, List<PuntoRuta> destinos) {
        validarEntrada(origen, destinos);
        String coordenadas = coordenadas(origen, destinos);
        try {
            OsrmTripResponse respuesta = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/trip/v1/driving/{coordinates}")
                            .queryParam("roundtrip", false)
                            .queryParam("source", "first")
                            .queryParam("destination", "any")
                            .queryParam("overview", false)
                            .build(coordenadas))
                    .retrieve()
                    .body(OsrmTripResponse.class);
            return convertir(respuesta, destinos.size());
        } catch (ExternalServiceUnavailableException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw noDisponible("OSRM no está disponible; no se puede planificar la entrega.", exception);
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
        return origen.comoOsrm() + ";" + destinos.stream().map(PuntoRuta::comoOsrm).reduce((a, b) -> a + ";" + b)
                .orElseThrow();
    }

    private RutaPlanificada convertir(OsrmTripResponse respuesta, int cantidadDestinos) {
        if (respuesta == null || !"Ok".equals(respuesta.code()) || respuesta.trips() == null
                || respuesta.trips().size() != 1 || respuesta.waypoints() == null
                || respuesta.waypoints().size() != cantidadDestinos + 1
                || respuesta.trips().getFirst() == null
                || respuesta.waypoints().stream().anyMatch(Objects::isNull)) {
            throw noDisponible("OSRM devolvió una respuesta incompleta para la planificación.", null);
        }
        OsrmTrip trip = respuesta.trips().getFirst();
        if (!esMedidaValida(trip.distance()) || !esMedidaValida(trip.duration())) {
            throw noDisponible("OSRM devolvió distancia o duración inválidas.", null);
        }

        if (respuesta.waypoints().getFirst().waypointIndex() == null
                || respuesta.waypoints().getFirst().waypointIndex() != 0) {
            throw noDisponible("OSRM no devolvió un origen válido para la ruta.", null);
        }
        List<WaypointConIndice> destinos = java.util.stream.IntStream.range(1, respuesta.waypoints().size())
                .mapToObj(indiceOriginal -> new WaypointConIndice(indiceOriginal - 1, respuesta.waypoints().get(indiceOriginal)))
                .toList();
        List<Integer> indices = destinos.stream().map(destino -> destino.waypoint().waypointIndex()).toList();
        if (indices.contains(null) || !indices.stream().sorted().toList()
                .equals(java.util.stream.IntStream.rangeClosed(1, cantidadDestinos).boxed().toList())) {
            throw noDisponible("OSRM no devolvió un orden completo de paradas.", null);
        }
        List<Integer> orden = destinos.stream()
                .sorted(Comparator.comparing(destino -> destino.waypoint().waypointIndex()))
                .map(WaypointConIndice::indiceOriginal)
                .toList();
        return new RutaPlanificada(orden, trip.distance(), trip.duration());
    }

    private boolean esMedidaValida(Double medida) {
        return medida != null && Double.isFinite(medida) && medida >= 0;
    }

    private ExternalServiceUnavailableException noDisponible(String message, Throwable cause) {
        return cause == null ? new ExternalServiceUnavailableException(message)
                : new ExternalServiceUnavailableException(message, cause);
    }

    private record OsrmTripResponse(String code, List<OsrmTrip> trips, List<OsrmWaypoint> waypoints) {
    }

    private record OsrmTrip(Double distance, Double duration) {
    }

    private record OsrmWaypoint(@JsonProperty("waypoint_index") Integer waypointIndex) {
    }

    private record WaypointConIndice(int indiceOriginal, OsrmWaypoint waypoint) {
    }
}
