package backend.llegoya.entregas.geocoding;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("llegoya.nominatim")
public record NominatimProperties(
        boolean enabled,
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        String countryCode,
        String userAgent,
        String acceptLanguage
) {

    public NominatimProperties {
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
        rejectControlCharacters(userAgent, "El User-Agent de Nominatim contiene caracteres inválidos.");
        rejectControlCharacters(acceptLanguage, "El idioma de Nominatim contiene caracteres inválidos.");
        try {
            Locale.LanguageRange.parse(acceptLanguage);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("El idioma de Nominatim no tiene un formato válido.");
        }
        if (enabled) {
            URI endpoint = URI.create(required(baseUrl, "La URL de Nominatim es obligatoria."));
            if (!("https".equalsIgnoreCase(endpoint.getScheme()) || "http".equalsIgnoreCase(endpoint.getScheme()))
                    || endpoint.getHost() == null || endpoint.getUserInfo() != null
                    || endpoint.getQuery() != null || endpoint.getFragment() != null) {
                throw new IllegalArgumentException("La URL de Nominatim no es válida.");
            }
            if ("nominatim.openstreetmap.org".equalsIgnoreCase(endpoint.getHost())) {
                throw new IllegalArgumentException("No se permite usar el Nominatim público con direcciones de entrega.");
            }
            baseUrl = endpoint.toASCIIString();
        } else {
            baseUrl = baseUrl == null ? "" : baseUrl.trim();
        }
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }

    private static void rejectControlCharacters(String value, String message) {
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(message);
        }
    }
}
