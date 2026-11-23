package backend.llegoya.entregas.meteo;

import java.time.Instant;

/**
 * Condiciones previstas en las unidades de RN02. La hora es el cierre del agregado
 * y el instante de la muestra puntual. Una muestra puntual adyacente queda fuera
 * del recorrido y se usa como referencia conservadora.
 */
public record HoraClima(
        Instant hora,
        double precipitacionMmHora,
        double rafagasVientoKmH,
        double visibilidadMetros,
        int codigoClima,
        boolean evaluarHoraPrecedente,
        boolean evaluarInstantaneos,
        boolean instantaneaAdyacente
) {

    public HoraClima(Instant hora, double precipitacionMmHora, double rafagasVientoKmH,
                    double visibilidadMetros, int codigoClima) {
        this(hora, precipitacionMmHora, rafagasVientoKmH, visibilidadMetros, codigoClima, true, true);
    }

    public HoraClima(Instant hora, double precipitacionMmHora, double rafagasVientoKmH,
                    double visibilidadMetros, int codigoClima,
                    boolean evaluarHoraPrecedente, boolean evaluarInstantaneos) {
        this(hora, precipitacionMmHora, rafagasVientoKmH, visibilidadMetros, codigoClima,
                evaluarHoraPrecedente, evaluarInstantaneos, false);
    }

    public HoraClima {
        if (hora == null) {
            throw new IllegalArgumentException("La hora del pronóstico es obligatoria.");
        }
        if (!Double.isFinite(precipitacionMmHora) || precipitacionMmHora < 0) {
            throw new IllegalArgumentException("La precipitación del pronóstico no es válida.");
        }
        if (!Double.isFinite(rafagasVientoKmH) || rafagasVientoKmH < 0) {
            throw new IllegalArgumentException("Las ráfagas del pronóstico no son válidas.");
        }
        if (!Double.isFinite(visibilidadMetros) || visibilidadMetros < 0) {
            throw new IllegalArgumentException("La visibilidad del pronóstico no es válida.");
        }
        if (codigoClima < 0 || codigoClima > 99) {
            throw new IllegalArgumentException("El código WMO del pronóstico no es válido.");
        }
    }
}
