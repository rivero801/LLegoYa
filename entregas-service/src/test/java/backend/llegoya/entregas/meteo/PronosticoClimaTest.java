package backend.llegoya.entregas.meteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PronosticoClimaTest {
    private static final Instant HORA = Instant.parse("2026-11-23T15:00:00Z");

    @Test
    void rechazaPronosticoNuloOVacio() {
        assertThatThrownBy(() -> new PronosticoClima(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PronosticoClima(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rechazaHoraNulaEnLaLista() {
        assertThatThrownBy(() -> new PronosticoClima(Arrays.asList(hora(), null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rechazaHorasDesordenadasODuplicadas() {
        var posterior = hora(HORA.plusSeconds(3600), 0, 0, 10000, 3);
        var anterior = hora(HORA, 0, 0, 10000, 3);

        assertThatThrownBy(() -> new PronosticoClima(List.of(posterior, anterior)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PronosticoClima(List.of(anterior, anterior)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rechazaValoresInvalidosDeUnaHora() {
        assertThatThrownBy(() -> new HoraClima(null, 0, 0, 10000, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, -1, 0, 10000, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, 0, -1, 10000, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, 0, 0, -1, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, Double.NaN, 0, 10000, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, 0, Double.POSITIVE_INFINITY, 10000, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, 0, 0, Double.NEGATIVE_INFINITY, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, 0, 0, 10000, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> hora(HORA, 0, 0, 10000, 100))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aceptaUnPronosticoOrdenado() {
        var pronostico = new PronosticoClima(List.of(
                hora(HORA, 0, 0, 10000, 3),
                hora(HORA.plusSeconds(3600), 1, 2, 9000, 61)));

        assertThat(pronostico.horas()).hasSize(2);
    }

    private static HoraClima hora() {
        return hora(HORA, 0, 0, 10000, 3);
    }

    private static HoraClima hora(Instant hora, double lluvia, double viento,
                                  double visibilidad, int codigo) {
        return new HoraClima(hora, lluvia, viento, visibilidad, codigo);
    }
}
