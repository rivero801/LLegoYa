package backend.llegoya.commons.exception;

/**
 * Catálogo centralizado de códigos de error funcionales y técnicos
 * definidos en los contratos internos (T04 - docs/CONTRATOS_INTERNOS.md).
 */
public final class ErrorCodes {

    // 400 Bad Request
    public static final String PARAMETRO_IDS_INVALIDO = "PARAMETRO_IDS_INVALIDO";
    public static final String REQUEST_PLANIFICACION_INVALIDO = "REQUEST_PLANIFICACION_INVALIDO";
    public static final String VALIDACION_INVALIDA = "VALIDACION_INVALIDA";
    public static final String SOLICITUD_INVALIDA = "SOLICITUD_INVALIDA";

    // 401 Unauthorized
    public static final String NO_AUTENTICADO = "NO_AUTENTICADO";

    // 403 Forbidden
    public static final String ACCESO_DENEGADO = "ACCESO_DENEGADO";

    // 404 Not Found
    public static final String RECURSO_NO_ENCONTRADO = "RECURSO_NO_ENCONTRADO";
    public static final String PEDIDOS_NO_ENCONTRADOS = "PEDIDOS_NO_ENCONTRADOS";

    // 405 / 415 HTTP Protocol
    public static final String METODO_NO_PERMITIDO = "METODO_NO_PERMITIDO";
    public static final String TIPO_CONTENIDO_NO_SOPORTADO = "TIPO_CONTENIDO_NO_SOPORTADO";

    // 409 Conflict
    public static final String PEDIDO_YA_COMPROMETIDO = "PEDIDO_YA_COMPROMETIDO";
    public static final String VEHICULO_NO_DISPONIBLE = "VEHICULO_NO_DISPONIBLE";
    public static final String TRANSICION_ESTADO_INVALIDA = "TRANSICION_ESTADO_INVALIDA";

    // 422 Unprocessable Entity
    public static final String CAPACIDAD_EXCEDIDA = "CAPACIDAD_EXCEDIDA";
    public static final String DEPOSITO_INCOMPATIBLE = "DEPOSITO_INCOMPATIBLE";
    public static final String CLIMA_ADVERSO = "CLIMA_ADVERSO";
    public static final String GEOCODIFICACION_FALLIDA = "GEOCODIFICACION_FALLIDA";

    // 503 Service Unavailable
    public static final String SERVICIO_REMOTO_NO_DISPONIBLE = "SERVICIO_REMOTO_NO_DISPONIBLE";

    // 500 Internal Server Error
    public static final String ERROR_INTERNO_SERVIDOR = "ERROR_INTERNO_SERVIDOR";

    private ErrorCodes() {
    }
}
