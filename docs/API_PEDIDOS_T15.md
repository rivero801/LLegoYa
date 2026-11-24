# API de pedidos (T15)

`pedidos-service` publica la API en el puerto `8081`. Administra pedidos, sus direcciones de destino y su historial de estados. Los errores usan el formato compartido `ErrorResponseDTO`.

## Alta

`POST /pedidos` registra el pedido, su dirección de destino, el estado inicial `PENDIENTE` y un token de seguimiento generado con 256 bits aleatorios. Antes de persistir, valida el depósito con `GET /depositos/{idDeposito}` de `entregas-service`. Un depósito inexistente o inactivo rechaza el alta; si Entregas no está disponible, responde `503` sin persistir.

Ejemplo de solicitud:

```json
{
  "idDeposito": 4,
  "destinatario": "Ana Sosa",
  "peso": 2.5,
  "volumen": 0.04,
  "valorDeclarado": 12000.0,
  "esFragil": true,
  "direccionDestino": {
    "calle": "Avenida Rafael Núñez",
    "altura": 4541,
    "piso": null,
    "departamento": null,
    "barrio": "Cerro de las Rosas",
    "ciudad": "Córdoba",
    "provincia": "Córdoba",
    "codigoPostal": "X5009",
    "latitud": -31.3662,
    "longitud": -64.2345
  }
}
```

Responde `201 Created`, `Location: /pedidos/{nroPedido}` y el pedido creado junto con `tokenSeguimiento`. Se validan campos obligatorios, longitudes, valores positivos y rangos de latitud/longitud.

## Consultas

- `GET /pedidos/{id}/historial-estados`: historial cronológico del pedido, reservado al rol `OPERADOR_LOGISTICO` (T20).
- `GET /pedidos?estado=PENDIENTE&idDeposito=4`: lista pedidos; ambos filtros son opcionales y se pueden combinar.
- `GET /pedidos/{id}`: obtiene un pedido por número.
- `GET /pedidos?ids=101,102`: consulta por lote para `entregas-service`. Rechaza listas vacías, valores no enteros o no positivos, duplicados (`400 PARAMETRO_IDS_INVALIDO`) e IDs inexistentes (`404 PEDIDOS_NO_ENCONTRADOS`, todo o nada). Conserva el orden solicitado y responde `PedidoResumenDTO`.
- `GET /seguimiento/{token}`: devuelve número, estado actual y fecha de creación; un token inexistente produce `404`.

### Historial y seguimiento público (T20)

`GET /pedidos/{id}/historial-estados` requiere autenticación con rol `OPERADOR_LOGISTICO`. Devuelve una lista cronológica con solo `estado`, `fechaInicio` y `fechaFin`. El intervalo vigente tiene `fechaFin: null`. Un pedido inexistente responde `404`.

```json
[
  {"estado": "PENDIENTE", "fechaInicio": "2026-11-20T12:00:00Z", "fechaFin": "2026-11-20T14:00:00Z"},
  {"estado": "EN_RUTA", "fechaInicio": "2026-11-20T14:00:00Z", "fechaFin": null}
]
```

`GET /seguimiento/{token}` es público y devuelve solamente `nroPedido`, `estado` y `fechaCreacion`. No expone destinatario, dirección, datos comerciales, contador de intentos ni el token recibido. Si el token es desconocido responde `404`.

Los estados aceptados como filtro son `PENDIENTE`, `EN_RUTA`, `ENTREGADO`, `DEVUELTO` y `CANCELADO`, sin distinguir mayúsculas. Los errores de validación responden `400`.

## Seguridad

Los endpoints de gestión requieren el rol `OPERADOR_LOGISTICO`; la consulta de seguimiento es pública mediante token. La consulta individual y por lote también admite identidad técnica según la política T12. Las llamadas de Pedidos a Entregas usan `TechnicalHttpClient` con Client Credentials.

Springdoc genera OpenAPI en `/v3/api-docs` y Swagger UI en `/swagger-ui.html`, pero la política de seguridad deniega esas rutas en acceso directo y el Gateway no las publica.
