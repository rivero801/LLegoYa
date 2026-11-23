package backend.llegoya.entregas.meteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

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

    @ParameterizedTest
    @ValueSource(strings = {"https://api.open-meteo.com:0", "https://api.open-meteo.com:65536",
            "https://api.open-meteo.com:", "https://api.open-meteo.com:-1"})
    void rechazaPuertosInvalidos(String url) {
        assertThatIllegalArgumentException().isThrownBy(() -> propiedades(url))
                .withMessageNotContaining(url)
                .withNoCause();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://api.open-meteo.com:1", "https://api.open-meteo.com:65535",
            "http://[::1]:8080", "https://api.open-meteo.com"})
    void conservaLosPuertosValidosOImplicitos(String url) {
        assertThat(propiedades(url).baseUrl()).isEqualTo(url);
    }

    @Test
    void rechazaTimeoutsQueElTransporteNoPuedeRepresentar() {
        for (Duration extremo : new Duration[]{Duration.ofNanos(999_999), Duration.ofSeconds(Long.MAX_VALUE)}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                    "https://api.open-meteo.com", extremo, Duration.ofSeconds(5)))
                    .withMessageContaining("no es representable").withNoCause();
            assertThatIllegalArgumentException().isThrownBy(() -> new OpenMeteoProperties(
                    "https://api.open-meteo.com", Duration.ofSeconds(2), extremo))
                    .withMessageContaining("no es representable").withNoCause();
        }
    }

    @Test
    void noPropagaElValorCrudoNiLaCausaDelParser() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> propiedades("https://marcador-sintetico:espacio invalido@example.test"))
                .withMessage("La URL de Open-Meteo no es válida.").withNoCause();
    }

    @Test
    void vinculaLaConfiguracionExistenteYSanitizaErroresDeBinding() {
        var entorno = new MockEnvironment()
                .withProperty("llegoya.openmeteo.base-url", "http://127.0.0.1:8080")
                .withProperty("llegoya.openmeteo.connect-timeout", "2s")
                .withProperty("llegoya.openmeteo.read-timeout", "PT5S");
        var propiedades = Binder.get(entorno).bind("llegoya.openmeteo", OpenMeteoProperties.class).get();
        assertThat(propiedades).isEqualTo(propiedades("http://127.0.0.1:8080"));

        entorno.setProperty("llegoya.openmeteo.base-url", "http://marcador-url:espacio invalido@example.test");
        assertThatThrownBy(() -> Binder.get(entorno).bind("llegoya.openmeteo", OpenMeteoProperties.class))
                .hasStackTraceContaining("La URL de Open-Meteo no es válida.")
                .satisfies(error -> assertThat(traza(error)).doesNotContain("marcador-url"));

        entorno.setProperty("llegoya.openmeteo.base-url", "http://127.0.0.1:8080");
        entorno.setProperty("llegoya.openmeteo.connect-timeout", "marcador-timeout");
        assertThatThrownBy(() -> Binder.get(entorno).bind("llegoya.openmeteo", OpenMeteoProperties.class))
                .hasStackTraceContaining("El formato del timeout de Open-Meteo no es válido.")
                .satisfies(error -> assertThat(traza(error)).doesNotContain("marcador-timeout"));
    }

    private String traza(Throwable error) {
        var texto = new StringWriter();
        error.printStackTrace(new PrintWriter(texto));
        return texto.toString();
    }

    private OpenMeteoProperties propiedades(String url) {
        return new OpenMeteoProperties(url, Duration.ofSeconds(2), Duration.ofSeconds(5));
    }
}
