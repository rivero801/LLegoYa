package backend.llegoya.commons.util;

public final class HeaderConstants {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String CORRELATION_ID_MDC_KEY = "correlationId";
    public static final String IDEMPOTENCY_KEY_HEADER = "X-Idempotency-Key";

    public static final String ROLE_OPERADOR_LOGISTICO = "OPERADOR_LOGISTICO";
    public static final String ROLE_REPARTIDOR = "REPARTIDOR";
    public static final String ROLE_ADMINISTRADOR = "ADMINISTRADOR";
    public static final String ROLE_INTERNAL_SERVICE = "INTERNAL_SERVICE";

    private HeaderConstants() {
    }
}
