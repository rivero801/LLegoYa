package backend.llegoya.entregas.geocoding;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class NominatimClient implements Geocodificador {
    private static final String PROVIDER_UNAVAILABLE = "El servicio de geocodificación no está disponible.";
    private final RestClient restClient;
    private final NominatimProperties properties;

    public NominatimClient(@Qualifier("nominatimRestClient") RestClient restClient,
                           NominatimProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    /**
     * Geocodifica los datos mínimos de una dirección. Nunca incorpora la consulta ni el cuerpo del
     * proveedor en el error, porque una dirección puede contener datos personales.
     */
    @Override
    public Coordenadas geocodificar(DireccionDTO direccion) {
        String consulta = consultaDe(direccion);
        try {
            List<NominatimResult> resultados = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/search")
                            .queryParam("q", consulta)
                            .queryParam("format", "jsonv2")
                            .queryParam("limit", 1)
                            .queryParam("countrycodes", properties.countryCode())
                            .build())
                    .retrieve()
                    .onStatus(this::esDireccionInvalida, (request, response) -> {
                        throw direccionInvalida("No se pudo geocodificar la dirección indicada.");
                    })
                    .onStatus(this::esProveedorNoDisponible, (request, response) -> {
                        throw proveedorNoDisponible();
                    })
                    .body(new ParameterizedTypeReference<>() { });

            if (resultados == null || resultados.isEmpty() || resultados.getFirst() == null) {
                throw direccionInvalida("No se encontró una ubicación para la dirección indicada.");
            }
            return resultados.getFirst().coordenadas();
        } catch (UnprocessableEntityException | ExternalServiceUnavailableException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw proveedorNoDisponible();
        }
    }

    private boolean esDireccionInvalida(HttpStatusCode status) {
        int value = status.value();
        return value == 400 || value == 404 || value == 422;
    }

    private boolean esProveedorNoDisponible(HttpStatusCode status) {
        return status.is3xxRedirection() || status.value() == 429 || status.is5xxServerError()
                || status.value() == 401 || status.value() == 403;
    }

    private String consultaDe(DireccionDTO direccion) {
        if (direccion == null || esVacio(direccion.calle()) || direccion.altura() == null
                || direccion.altura() < 1 || esVacio(direccion.ciudad()) || esVacio(direccion.provincia())) {
            throw direccionInvalida("La dirección requiere calle, altura, ciudad y provincia válidas.");
        }
        return "%s %d, %s, %s".formatted(direccion.calle().trim(), direccion.altura(),
                direccion.ciudad().trim(), direccion.provincia().trim());
    }

    private boolean esVacio(String value) {
        return value == null || value.isBlank();
    }

    private UnprocessableEntityException direccionInvalida(String message) {
        return new UnprocessableEntityException(ErrorCodes.GEOCODIFICACION_FALLIDA, message);
    }

    private ExternalServiceUnavailableException proveedorNoDisponible() {
        return new ExternalServiceUnavailableException(PROVIDER_UNAVAILABLE);
    }

    private record NominatimResult(String lat, String lon) {
        Coordenadas coordenadas() {
            if (lat == null || lat.isBlank() || lon == null || lon.isBlank()) {
                throw new UnprocessableEntityException(ErrorCodes.GEOCODIFICACION_FALLIDA,
                        "Nominatim devolvió coordenadas incompletas.");
            }
            try {
                return new Coordenadas(Double.parseDouble(lat), Double.parseDouble(lon));
            } catch (IllegalArgumentException exception) {
                throw new UnprocessableEntityException(ErrorCodes.GEOCODIFICACION_FALLIDA,
                        "Nominatim devolvió coordenadas inválidas.");
            }
        }
    }
}
