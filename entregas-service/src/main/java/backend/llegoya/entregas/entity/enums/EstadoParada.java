package backend.llegoya.entregas.entity.enums;

public enum EstadoParada {
    PENDIENTE,
    ENTREGADA,
    FALLIDA;

    public boolean esFinal() {
        return this == ENTREGADA || this == FALLIDA;
    }
}

