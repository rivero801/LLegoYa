package backend.llegoya.entregas.meteo;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.convert.DurationStyle;

/** Configuración del cliente Open-Meteo. La URL permite reemplazar el proveedor público por uno local. */
@ConfigurationProperties("llegoya.openmeteo")
public record OpenMeteoProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
    private static final String URL_INVALIDA = "La URL de Open-Meteo no es válida.";

    @ConstructorBinding
    OpenMeteoProperties(String baseUrl, String connectTimeout, String readTimeout) {
        this(baseUrl, leerTimeout(connectTimeout), leerTimeout(readTimeout));
    }

    public OpenMeteoProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("La URL de Open-Meteo es obligatoria.");
        }
        baseUrl = baseUrl.trim();
        URI endpoint;
        try {
            endpoint = URI.create(baseUrl);
        } catch (IllegalArgumentException exception) {
            // El parser incluye el valor original de la URL en la causa.
            throw new IllegalArgumentException(URL_INVALIDA);
        }
        if (!("https".equalsIgnoreCase(endpoint.getScheme()) || "http".equalsIgnoreCase(endpoint.getScheme()))
                || endpoint.getHost() == null || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null || endpoint.getFragment() != null) {
            throw new IllegalArgumentException(URL_INVALIDA);
        }
        int puerto = endpoint.getPort();
        if (endpoint.getRawAuthority().endsWith(":") || puerto == 0 || puerto > 65_535) {
            throw new IllegalArgumentException("El puerto de Open-Meteo debe estar entre 1 y 65535.");
        }
        validarTimeout(connectTimeout);
        validarTimeout(readTimeout);
    }

    private static void validarTimeout(Duration timeout) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Los timeouts de Open-Meteo deben ser positivos.");
        }
        // Spring usa milisegundos para la lectura del cuerpo y el transporte JDK usa nanosegundos.
        if (timeout.compareTo(Duration.ofMillis(1)) < 0 || timeout.compareTo(Duration.ofNanos(Long.MAX_VALUE)) > 0) {
            throw new IllegalArgumentException("El timeout de Open-Meteo no es representable por el transporte.");
        }
    }

    private static Duration leerTimeout(String valor) {
        if (valor == null) {
            return null;
        }
        try {
            return DurationStyle.detectAndParse(valor);
        } catch (RuntimeException e) {
            // El error de conversión estándar puede reproducir el valor ingresado en el diagnóstico de arranque.
            throw new IllegalArgumentException("El formato del timeout de Open-Meteo no es válido.");
        }
    }
}
