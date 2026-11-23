package backend.llegoya.entregas.geocoding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class NominatimPropertiesTest {

    @Test
    void normalizaPaisYRechazaConfiguracionInsegura() {
        var properties = properties("AR", "https://nominatim.example");
        assertThat(properties.countryCode()).isEqualTo("ar");

        assertThatIllegalArgumentException().isThrownBy(() -> properties("arg", "https://nominatim.example"));
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://nominatim.example/search?q=calle"));
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://nominatim.openstreetmap.org"));
        assertThatIllegalArgumentException().isThrownBy(() -> new NominatimProperties(true,
                "https://nominatim.example", Duration.ofSeconds(2), Duration.ofSeconds(5), "ar",
                "LlegoYa-test/1.0", "es-AR\nmalicioso"));
    }

    private NominatimProperties properties(String country, String baseUrl) {
        return new NominatimProperties(true, baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(5),
                country, "LlegoYa-test/1.0", "es-AR");
    }
}
