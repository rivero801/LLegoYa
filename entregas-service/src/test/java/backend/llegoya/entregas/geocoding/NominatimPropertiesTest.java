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

    @Test
    void bloqueaElHostPublicoAunqueCambienMayusculasOPuntoFinal() {
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://NOMINATIM.OPENSTREETMAP.ORG"));
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://nominatim.openstreetmap.org."));
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://NoMiNaTiM.OpEnStReEtMaP.oRg:443"));
        assertThatIllegalArgumentException().isThrownBy(() -> new NominatimProperties(false,
                "https://nominatim.openstreetmap.org", Duration.ofSeconds(2), Duration.ofSeconds(5), "ar",
                "LlegoYa-test/1.0", "es-AR"));
    }

    @Test
    void rechazaElEncabezadoAcceptLanguageDentroDelValor() {
        assertThatIllegalArgumentException().isThrownBy(() -> propertiesConIdioma("Accept-Language: es-AR"));
        assertThatIllegalArgumentException().isThrownBy(() -> propertiesConIdioma("es-AR, Accept-Language: en"));
        assertThat(propertiesConIdioma("es-AR,es;q=0.9").acceptLanguage()).isEqualTo("es-AR,es;q=0.9");
    }

    @Test
    void validaElRangoDelPuertoAlCargarLaConfiguracion() {
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://nominatim.example:0"));
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://nominatim.example:65536"));
        assertThatIllegalArgumentException().isThrownBy(() -> properties("ar", "https://nominatim.example:99999"));
        assertThat(properties("ar", "https://nominatim.example:65535").baseUrl())
                .isEqualTo("https://nominatim.example:65535");

        assertThatIllegalArgumentException().isThrownBy(() -> new NominatimProperties(false,
                "https://nominatim.example:65536", Duration.ofSeconds(2), Duration.ofSeconds(5), "ar",
                "LlegoYa-test/1.0", "es-AR"));
    }

    private NominatimProperties properties(String country, String baseUrl) {
        return new NominatimProperties(true, baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(5),
                country, "LlegoYa-test/1.0", "es-AR");
    }

    private NominatimProperties propertiesConIdioma(String acceptLanguage) {
        return new NominatimProperties(true, "https://nominatim.example", Duration.ofSeconds(2),
                Duration.ofSeconds(5), "ar", "LlegoYa-test/1.0", acceptLanguage);
    }
}
