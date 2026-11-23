package backend.llegoya.entregas.meteo;

import java.util.List;
import java.util.stream.Collectors;

/** Resultado de aplicar RN02 a un pronóstico. */
public record EvaluacionClima(boolean apto, List<AlertaClima> alertas) {

    public EvaluacionClima {
        alertas = alertas == null ? List.of() : List.copyOf(alertas);
        if (apto != alertas.isEmpty()) {
            throw new IllegalArgumentException("La evaluación de clima es inconsistente.");
        }
    }

    public String mensaje() {
        if (apto) {
            return "Clima apto para la planificación.";
        }
        return "Clima adverso: " + alertas.stream()
                .map(AlertaClima::descripcion)
                .collect(Collectors.joining("; "));
    }
}
