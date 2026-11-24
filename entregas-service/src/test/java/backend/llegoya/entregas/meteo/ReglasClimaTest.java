package backend.llegoya.entregas.meteo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReglasClimaTest {
    private static final Instant HORA = Instant.parse("2026-11-23T15:00:00Z");
    private final ReglasClima reglas = new ReglasClima();

    @Test
    void sinAlertasCuandoElClimaEsApto() {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 19.99, 69.99, 200.0, 3)));

        assertThat(evaluacion.apto()).isTrue();
        assertThat(evaluacion.alertas()).isEmpty();
        assertThat(evaluacion.mensaje()).isEqualTo("Clima apto para la planificación.");
    }

    @Test
    void bloqueaConLluviaEnElUmbral() {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 20.0, 0, 10000, 3)));

        assertThat(evaluacion.apto()).isFalse();
        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.LLUVIA_INTENSA);
            assertThat(alerta.descripcion()).contains("20.0 mm/h").contains("umbral 20.0 mm/h");
        });
    }

    @ParameterizedTest
    @ValueSource(doubles = {20.01, 25.0, 50.0, 100.0})
    void bloqueaConLluviaSuperiorAlUmbral(double lluvia) {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, lluvia, 0, 10000, 3)));

        assertThat(evaluacion.apto()).isFalse();
        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.LLUVIA_INTENSA);
            assertThat(alerta.descripcion()).contains(String.valueOf(lluvia)).contains("umbral 20.0 mm/h");
        });
    }

    @Test
    void noBloqueaConLluviaJustoDebajoDelUmbral() {
        assertThat(reglas.evaluar(pronostico(hora(HORA, 19.99, 0, 10000, 3))).apto()).isTrue();
    }

    @Test
    void bloqueaConRafagasEnElUmbral() {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 0, 70.0, 10000, 3)));

        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.RAFAGAS_VIENTO);
            assertThat(alerta.descripcion()).contains("70.0 km/h").contains("umbral 70.0 km/h");
        });
    }

    @ParameterizedTest
    @ValueSource(doubles = {70.01, 85.0, 120.0, 150.0})
    void bloqueaConRafagasSuperiorAlUmbral(double viento) {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 0, viento, 10000, 3)));

        assertThat(evaluacion.apto()).isFalse();
        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.RAFAGAS_VIENTO);
            assertThat(alerta.descripcion()).contains(String.valueOf(viento)).contains("umbral 70.0 km/h");
        });
    }

    @Test
    void noBloqueaConRafagasJustoDebajoDelUmbral() {
        assertThat(reglas.evaluar(pronostico(hora(HORA, 0, 69.99, 10000, 3))).apto()).isTrue();
    }

    @Test
    void bloqueaConVisibilidadInferiorAlUmbral() {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 0, 0, 199.99, 3)));

        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.VISIBILIDAD_REDUCIDA);
            assertThat(alerta.descripcion()).contains("199.99 m").contains("umbral mínimo 200.0 m");
        });
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 50.0, 100.0, 150.0, 199.0})
    void bloqueaConVisibilidadInferiorAlUmbralValores(double visibilidad) {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 0, 0, visibilidad, 3)));

        assertThat(evaluacion.apto()).isFalse();
        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.VISIBILIDAD_REDUCIDA);
            assertThat(alerta.descripcion()).contains(String.valueOf(visibilidad)).contains("umbral mínimo 200.0 m");
        });
    }

    @Test
    void noBloqueaConVisibilidadEnElUmbral() {
        assertThat(reglas.evaluar(pronostico(hora(HORA, 0, 0, 200.0, 3))).apto()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(doubles = {200.01, 500.0, 1000.0, 10000.0})
    void noBloqueaConVisibilidadSuperiorAlUmbral(double visibilidad) {
        assertThat(reglas.evaluar(pronostico(hora(HORA, 0, 0, visibilidad, 3))).apto()).isTrue();
    }

    @Test
    void conservaLosLimitesExactosDePrecipitacion() {
        for (double valor : new double[]{Math.nextDown(20.0), 20.0, Math.nextUp(20.0)}) {
            assertThat(reglas.evaluar(pronostico(hora(HORA, valor, 0, 1000, 0))).apto())
                    .isEqualTo(valor < 20.0);
        }
    }

    @Test
    void conservaLosLimitesExactosDeRafagas() {
        for (double valor : new double[]{Math.nextDown(70.0), 70.0, Math.nextUp(70.0)}) {
            assertThat(reglas.evaluar(pronostico(hora(HORA, 0, valor, 1000, 0))).apto())
                    .isEqualTo(valor < 70.0);
        }
    }

    @Test
    void conservaLosLimitesExactosDeVisibilidad() {
        for (double valor : new double[]{Math.nextDown(200.0), 200.0, Math.nextUp(200.0)}) {
            assertThat(reglas.evaluar(pronostico(hora(HORA, 0, 0, valor, 0))).apto())
                    .isEqualTo(valor >= 200.0);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {96, 99})
    void bloqueaConTormentaConGranizo(int codigo) {
        var evaluacion = reglas.evaluar(pronostico(hora(HORA, 0, 0, 10000, codigo)));

        assertThat(evaluacion.alertas()).singleElement().satisfies(alerta -> {
            assertThat(alerta.tipo()).isEqualTo(TipoAlertaClima.TORMENTA_CON_GRANIZO);
            assertThat(alerta.descripcion()).contains("código WMO " + codigo);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {95, 97})
    void noBloqueaConTormentaSinGranizo(int codigo) {
        assertThat(reglas.evaluar(pronostico(hora(HORA, 0, 0, 10000, codigo))).apto()).isTrue();
    }

    @Test
    void reportaElPeorValorDeCadaCondicion() {
        var pronostico = new PronosticoClima(List.of(
                hora(HORA, 25.0, 80.0, 150.0, 96),
                hora(HORA.plusSeconds(3600), 30.0, 75.0, 100.0, 3),
                hora(HORA.plusSeconds(7200), 21.0, 90.0, 180.0, 99)));

        var evaluacion = reglas.evaluar(pronostico);

        assertThat(evaluacion.alertas()).extracting(AlertaClima::tipo).containsExactly(
                TipoAlertaClima.LLUVIA_INTENSA,
                TipoAlertaClima.RAFAGAS_VIENTO,
                TipoAlertaClima.VISIBILIDAD_REDUCIDA,
                TipoAlertaClima.TORMENTA_CON_GRANIZO);
        assertThat(evaluacion.mensaje())
                .contains("30.0 mm/h", HORA.plusSeconds(3600).toString())
                .contains("90.0 km/h", HORA.plusSeconds(7200).toString())
                .contains("100.0 m", HORA.plusSeconds(3600).toString())
                .contains("código WMO 96", HORA.toString());
    }

    @Test
    void rechazaPronosticoNulo() {
        assertThatThrownBy(() -> reglas.evaluar(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static PronosticoClima pronostico(HoraClima hora) {
        return new PronosticoClima(List.of(hora));
    }

    private static HoraClima hora(Instant hora, double lluvia, double viento,
                                  double visibilidad, int codigo) {
        return new HoraClima(hora, lluvia, viento, visibilidad, codigo);
    }
}
