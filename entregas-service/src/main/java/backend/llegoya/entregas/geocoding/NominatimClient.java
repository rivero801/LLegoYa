package backend.llegoya.entregas.geocoding;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class NominatimClient {
    private final RestClient restClient;
    private final NominatimProperties properties;

    public NominatimClient(@Qualifier("nominatimRestClient") RestClient restClient,
                           NominatimProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    /** Geocodifica una dirección; dirección inválida produce 422 y una falla remota, 503. */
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
                    .body(new ParameterizedTypeReference<>() { });

            if (resultados == null || resultados.isEmpty()) {
                throw direccionInvalida("No se encontró una ubicación para la dirección indicada.");
            }
            return resultados.getFirst().coordenadas();
        } catch (UnprocessableEntityException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw new ExternalServiceUnavailableException(
                    "Nominatim no está disponible; no se puede planificar la entrega.", exception);
        }
    }

    private String consultaDe(DireccionDTO direccion) {
        if (direccion == null || esVacio(direccion.calle()) || direccion.altura() == null
                || direccion.altura() < 1 || esVacio(direccion.ciudad()) || esVacio(direccion.provincia())) {
            throw direccionInvalida("La dirección requiere calle, altura, ciudad y provincia válidas.");
        }
        return "%s %d, %s, %s, Argentina".formatted(
                direccion.calle().trim(), direccion.altura(), direccion.ciudad().trim(), direccion.provincia().trim());
    }

    private boolean esVacio(String value) {
        return value == null || value.isBlank();
    }

    private UnprocessableEntityException direccionInvalida(String message) {
        return new UnprocessableEntityException(ErrorCodes.GEOCODIFICACION_FALLIDA, message);
    }

    private record NominatimResult(String lat, String lon) {
        Coordenadas coordenadas() {
            try {
                double latitud = Double.parseDouble(lat);
                double longitud = Double.parseDouble(lon);
                if (!Double.isFinite(latitud) || !Double.isFinite(longitud)
                        || latitud < -90 || latitud > 90 || longitud < -180 || longitud > 180) {
                    throw new NumberFormatException("Coordenadas fuera de rango");
                }
                return new Coordenadas(latitud, longitud);
            } catch (NumberFormatException exception) {
                throw new UnprocessableEntityException(ErrorCodes.GEOCODIFICACION_FALLIDA,
                        "Nominatim devolvió coordenadas inválidas.", exception);
            }
        }
    }
}
