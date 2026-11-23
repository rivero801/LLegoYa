package backend.llegoya.entregas.geocoding;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
        if (!properties.enabled()) {
            throw proveedorNoDisponible();
        }
        try {
            List<NominatimResult> resultados = restClient.get()
                    .uri(uriDeBusqueda(consulta))
                    .retrieve()
                    .onStatus(this::esProveedorNoDisponible, (request, response) -> {
                        throw proveedorNoDisponible();
                    })
                    .body(new ParameterizedTypeReference<>() { });

            if (resultados != null && resultados.isEmpty()) {
                throw direccionInvalida("No se encontró una ubicación para la dirección indicada.");
            }
            if (resultados == null || resultados.getFirst() == null) {
                throw proveedorNoDisponible();
            }
            return resultados.getFirst().coordenadas();
        } catch (UnprocessableEntityException | ExternalServiceUnavailableException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw proveedorNoDisponible();
        }
    }

    private boolean esProveedorNoDisponible(HttpStatusCode status) {
        return status.isError() || status.is3xxRedirection();
    }

    private URI uriDeBusqueda(String consulta) {
        String baseUrl = properties.baseUrl();
        String separator = baseUrl.endsWith("/") ? "" : "/";
        String query = "q=" + encodeQueryValue(consulta)
                + "&format=jsonv2&limit=1&countrycodes=" + encodeQueryValue(properties.countryCode());
        return URI.create(baseUrl + separator + "search?" + query);
    }

    private String encodeQueryValue(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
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
                throw new ExternalServiceUnavailableException(PROVIDER_UNAVAILABLE);
            }
            try {
                return new Coordenadas(Double.parseDouble(lat), Double.parseDouble(lon));
            } catch (IllegalArgumentException exception) {
                throw new ExternalServiceUnavailableException(PROVIDER_UNAVAILABLE);
            }
        }
    }
}
