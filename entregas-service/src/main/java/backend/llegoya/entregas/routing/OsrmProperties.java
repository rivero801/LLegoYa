package backend.llegoya.entregas.routing;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("llegoya.osrm")
public record OsrmProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
}
