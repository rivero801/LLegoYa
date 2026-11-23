package backend.llegoya.entregas.geocoding;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("llegoya.nominatim")
public record NominatimProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        String countryCode,
        String userAgent,
        String acceptLanguage
) {

    public NominatimProperties {
        URI endpoint = URI.create(baseUrl);
        if (!("https".equalsIgnoreCase(endpoint.getScheme()) || "http".equalsIgnoreCase(endpoint.getScheme()))
                || endpoint.getHost() == null || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null || endpoint.getFragment() != null) {
            throw new IllegalArgumentException("La URL de Nominatim no es válida.");
        }
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("Los timeouts de Nominatim deben ser positivos.");
        }
        countryCode = required(countryCode, "El país de Nominatim es obligatorio.").toLowerCase(Locale.ROOT);
        if (!countryCode.matches("[a-z]{2}")) {
            throw new IllegalArgumentException("El país de Nominatim debe ser ISO 3166-1 alpha-2.");
        }
        userAgent = required(userAgent, "El User-Agent de Nominatim es obligatorio.");
        acceptLanguage = required(acceptLanguage, "El idioma de Nominatim es obligatorio.");
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
