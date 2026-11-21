package backend.llegoya.entregas.geocoding;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("llegoya.nominatim")
public record NominatimProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        String countryCode,
        String userAgent
) {
}
