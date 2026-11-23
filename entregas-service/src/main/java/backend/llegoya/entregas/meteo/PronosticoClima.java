package backend.llegoya.entregas.meteo;

import java.util.List;
import java.util.Objects;

/** Pronóstico horario de una zona, ordenado cronológicamente y sin horas duplicadas. */
public record PronosticoClima(List<HoraClima> horas) {

    public PronosticoClima {
        if (horas == null || horas.isEmpty()) {
            throw new IllegalArgumentException("El pronóstico debe contener al menos una hora.");
        }
        if (horas.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("El pronóstico contiene una hora vacía.");
        }
        for (int indice = 1; indice < horas.size(); indice++) {
            if (!horas.get(indice).hora().isAfter(horas.get(indice - 1).hora())) {
                throw new IllegalArgumentException("El pronóstico debe estar ordenado por hora y sin duplicados.");
            }
        }
        horas = List.copyOf(horas);
    }
}
