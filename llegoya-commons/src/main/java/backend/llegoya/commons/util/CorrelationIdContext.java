package backend.llegoya.commons.util;

import org.slf4j.MDC;

import java.util.UUID;

public final class CorrelationIdContext {

    private CorrelationIdContext() {
    }

    public static String getCurrentOrGenerate() {
        String current = MDC.get(HeaderConstants.CORRELATION_ID_MDC_KEY);
        if (current == null || current.isBlank()) {
            current = UUID.randomUUID().toString();
            MDC.put(HeaderConstants.CORRELATION_ID_MDC_KEY, current);
        }
        return current;
    }

    public static String getCurrent() {
        return MDC.get(HeaderConstants.CORRELATION_ID_MDC_KEY);
    }

    public static void set(String correlationId) {
        if (correlationId != null && !correlationId.isBlank()) {
            MDC.put(HeaderConstants.CORRELATION_ID_MDC_KEY, correlationId.trim());
        }
    }

    public static void clear() {
        MDC.remove(HeaderConstants.CORRELATION_ID_MDC_KEY);
    }
}
