package backend.llegoya.entregas.meteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class OpenMeteoPropertiesTest {

    @Test
    void aceptaUrlYTimeoutsValidos() {
        var properties = new OpenMeteoProperties(" https://api.open-meteo.com ",
                Duration.ofSeconds(2), Duration.ofSeconds(5));

        assertThat(properties.baseUrl()).isEqualTo("https://api.open-meteo.com");
        assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void rechazaUrlInvalida() {
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(null,
                Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(" ",
                Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties("api.open-meteo.com",
                Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties("ftp://api.open-meteo.com",
                Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://user:pass@api.open-meteo.com", Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://api.open-meteo.com?x=1", Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://api.open-meteo.com#x", Duration.ofSeconds(2), Duration.ofSeconds(5)));
    }

    @Test
    void rechazaTimeoutsNoPositivos() {
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://api.open-meteo.com", Duration.ZERO, Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://api.open-meteo.com", Duration.ofSeconds(2), Duration.ofSeconds(-1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://api.open-meteo.com", null, Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                "https://api.open-meteo.com", Duration.ofSeconds(2), null));
    }
}
