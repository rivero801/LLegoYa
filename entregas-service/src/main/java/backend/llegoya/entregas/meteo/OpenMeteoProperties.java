package backend.llegoya.entregas.meteo;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuración del cliente Open-Meteo. La URL permite reemplazar el proveedor público por uno local. */
@ConfigurationProperties("llegoya.openmeteo")
public record OpenMeteoProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {

    public OpenMeteoProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("La URL de Open-Meteo es obligatoria.");
        }
        baseUrl = baseUrl.trim();
        URI endpoint;
        try {
            endpoint = URI.create(baseUrl);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("La URL de Open-Meteo no es válida.", exception);
        }
        if (!("https".equalsIgnoreCase(endpoint.getScheme()) || "http".equalsIgnoreCase(endpoint.getScheme()))
                || endpoint.getHost() == null || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null || endpoint.getFragment() != null) {
            throw new IllegalArgumentException("La URL de Open-Meteo no es válida.");
        }
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("Los timeouts de Open-Meteo deben ser positivos.");
        }
    }
}
