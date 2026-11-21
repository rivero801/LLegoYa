package backend.llegoya.entregas.entity.enums;

public enum EstadoVehiculo {
    DISPONIBLE,
    EN_VIAJE,
    EN_MANTENIMIENTO,
    DE_BAJA;

    public boolean esOperativo() {
        return this == DISPONIBLE || this == EN_VIAJE;
    }
}
