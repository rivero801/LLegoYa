package backend.llegoya.entregas.entity.enums;

public enum EstadoEntrega {
    PLANIFICADO,
    EN_CURSO,
    FINALIZADO;

    public boolean esActiva() {
        return this == PLANIFICADO || this == EN_CURSO;
    }
}

