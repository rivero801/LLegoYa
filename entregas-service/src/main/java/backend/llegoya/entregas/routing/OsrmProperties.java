package backend.llegoya.entregas.routing;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuración del cliente OSRM. La URL permite reemplazar el proveedor público por uno local. */
@ConfigurationProperties("llegoya.osrm")
public record OsrmProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {

    public OsrmProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("La URL de OSRM es obligatoria.");
        }
        baseUrl = baseUrl.trim();
        URI endpoint;
        try {
            endpoint = URI.create(baseUrl);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("La URL de OSRM no es válida.", exception);
        }
        if (!("https".equalsIgnoreCase(endpoint.getScheme()) || "http".equalsIgnoreCase(endpoint.getScheme()))
                || endpoint.getHost() == null || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null || endpoint.getFragment() != null) {
            throw new IllegalArgumentException("La URL de OSRM no es válida.");
        }
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("Los timeouts de OSRM deben ser positivos.");
        }
    }
}
