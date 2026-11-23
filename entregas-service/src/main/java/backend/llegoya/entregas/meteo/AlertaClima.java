package backend.llegoya.entregas.meteo;

import java.time.Instant;

/** Alerta de una condición adversa detectada en el pronóstico. */
public record AlertaClima(TipoAlertaClima tipo, Instant hora, String descripcion) {

    public AlertaClima {
        if (tipo == null) {
            throw new IllegalArgumentException("El tipo de alerta es obligatorio.");
        }
        if (hora == null) {
            throw new IllegalArgumentException("La hora de la alerta es obligatoria.");
        }
        if (descripcion == null || descripcion.isBlank()) {
            throw new IllegalArgumentException("La descripción de la alerta es obligatoria.");
        }
        descripcion = descripcion.trim();
    }
}
