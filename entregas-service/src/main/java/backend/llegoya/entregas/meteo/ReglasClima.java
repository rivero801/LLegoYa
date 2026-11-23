package backend.llegoya.entregas.meteo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Reglas de umbral de RN02.
 *
 * <p>Una planificación se bloquea cuando el pronóstico supera cualquiera de estos límites:
 * precipitación mayor o igual a 20 mm/h, ráfagas mayor o igual a 70 km/h, visibilidad inferior
 * a 200 m o tormenta con granizo (códigos WMO 96 y 99).</p>
 */
@Component
public class ReglasClima {

    public static final double UMBRAL_LLUVIA_MM_H = 20.0;
    public static final double UMBRAL_RAFAGAS_KM_H = 70.0;
    public static final double UMBRAL_VISIBILIDAD_M = 200.0;
    public static final Set<Integer> CODIGOS_TORMENTA_GRANIZO = Set.of(96, 99);

    public EvaluacionClima evaluar(PronosticoClima pronostico) {
        if (pronostico == null) {
            throw new IllegalArgumentException("El pronóstico es obligatorio.");
        }
        List<AlertaClima> alertas = new ArrayList<>();

        peorLluvia(pronostico).ifPresent(hora -> alertas.add(new AlertaClima(
                TipoAlertaClima.LLUVIA_INTENSA, hora.hora(),
                String.format(Locale.ROOT,
                        "Lluvia intensa de %s mm/h prevista en la hora meteorológica que termina a las %s (umbral %s mm/h).",
                        hora.precipitacionMmHora(), hora.hora(), UMBRAL_LLUVIA_MM_H))));

        peorViento(pronostico).ifPresent(hora -> alertas.add(new AlertaClima(
                TipoAlertaClima.RAFAGAS_VIENTO, hora.hora(),
                String.format(Locale.ROOT,
                        "Ráfagas de viento de %s km/h previstas en la hora meteorológica que termina a las %s (umbral %s km/h).",
                        hora.rafagasVientoKmH(), hora.hora(), UMBRAL_RAFAGAS_KM_H))));

        peorVisibilidad(pronostico).ifPresent(hora -> alertas.add(new AlertaClima(
                TipoAlertaClima.VISIBILIDAD_REDUCIDA, hora.hora(),
                String.format(Locale.ROOT,
                        "Visibilidad de %s m %s (umbral mínimo %s m).",
                        hora.visibilidadMetros(), descripcionMuestra(hora), UMBRAL_VISIBILIDAD_M))));

        primeraTormentaGranizo(pronostico).ifPresent(hora -> alertas.add(new AlertaClima(
                TipoAlertaClima.TORMENTA_CON_GRANIZO, hora.hora(),
                String.format(Locale.ROOT,
                        "Tormenta con granizo %s (código WMO %d).",
                        descripcionMuestra(hora), hora.codigoClima()))));

        return new EvaluacionClima(alertas.isEmpty(), alertas);
    }

    private String descripcionMuestra(HoraClima hora) {
        return hora.instantaneaAdyacente()
                ? "en la muestra horaria adyacente al recorrido (" + hora.hora() + ")"
                : "en la muestra horaria de las " + hora.hora();
    }

    private Optional<HoraClima> peorLluvia(PronosticoClima pronostico) {
        HoraClima peor = null;
        for (HoraClima hora : pronostico.horas()) {
            if (hora.evaluarHoraPrecedente() && hora.precipitacionMmHora() >= UMBRAL_LLUVIA_MM_H
                    && (peor == null || hora.precipitacionMmHora() > peor.precipitacionMmHora())) {
                peor = hora;
            }
        }
        return Optional.ofNullable(peor);
    }

    private Optional<HoraClima> peorViento(PronosticoClima pronostico) {
        HoraClima peor = null;
        for (HoraClima hora : pronostico.horas()) {
            if (hora.evaluarHoraPrecedente() && hora.rafagasVientoKmH() >= UMBRAL_RAFAGAS_KM_H
                    && (peor == null || hora.rafagasVientoKmH() > peor.rafagasVientoKmH())) {
                peor = hora;
            }
        }
        return Optional.ofNullable(peor);
    }

    private Optional<HoraClima> peorVisibilidad(PronosticoClima pronostico) {
        HoraClima peor = null;
        for (HoraClima hora : pronostico.horas()) {
            if (hora.evaluarInstantaneos() && hora.visibilidadMetros() < UMBRAL_VISIBILIDAD_M
                    && (peor == null || hora.visibilidadMetros() < peor.visibilidadMetros())) {
                peor = hora;
            }
        }
        return Optional.ofNullable(peor);
    }

    private Optional<HoraClima> primeraTormentaGranizo(PronosticoClima pronostico) {
        return pronostico.horas().stream()
                .filter(HoraClima::evaluarInstantaneos)
                .filter(hora -> CODIGOS_TORMENTA_GRANIZO.contains(hora.codigoClima()))
                .findFirst();
    }
}
