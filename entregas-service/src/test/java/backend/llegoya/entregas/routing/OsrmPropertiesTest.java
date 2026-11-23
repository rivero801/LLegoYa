package backend.llegoya.entregas.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class OsrmPropertiesTest {

    @Test
    void aceptaUrlYTimeoutsValidos() {
        var properties = new OsrmProperties(" http://localhost:5000 ", Duration.ofSeconds(2),
                Duration.ofSeconds(5));

        assertThat(properties.baseUrl()).isEqualTo("http://localhost:5000");
        assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void rechazaUrlInvalida() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("localhost:5000", Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("ftp://localhost:5000", Duration.ofSeconds(2), Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("http://user:pass@localhost:5000", Duration.ofSeconds(2),
                        Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("http://localhost:5000?x=1", Duration.ofSeconds(2),
                        Duration.ofSeconds(5)));
    }

    @Test
    void rechazaTimeoutsNoPositivos() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("http://localhost:5000", Duration.ZERO, Duration.ofSeconds(5)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("http://localhost:5000", Duration.ofSeconds(2), Duration.ofSeconds(-1)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new OsrmProperties("http://localhost:5000", null, Duration.ofSeconds(5)));
    }
}
