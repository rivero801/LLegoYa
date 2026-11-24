# Contratos de Colaboración Interna y Manejo de Fallas (`entregas-service` ↔ `pedidos-service`)

Este documento define la comunicación REST entre **`entregas-service`** (`http://localhost:8082`) y **`pedidos-service`** (`http://localhost:8081`), los DTOs compartidos y los resultados de reintentos. T35 agrega recuperación durable del comando de intento fallido; los límites para los demás comandos se detallan en [Idempotencia y manejo de resultados inciertos](IDEMPOTENCIA_Y_RECUPERACION.md).

---

## 1. Propiedad de Datos, Referencias Lógicas y DTOs (`llegoya-commons`)

### 1.1. Dueños de Entidades en `llegoya_db` (`docs/DER.md`)
La instalación local usa una base PostgreSQL (`llegoya_db`) y dos esquemas con permisos separados. Cada microservicio es dueño de su dominio y accede a sus tablas con su propio usuario de aplicación; la integración entre dominios se realiza por API, sin consultar directamente las tablas ajenas:
- **`pedidos-service` (`:8081`):** Propietario de `PEDIDO`, `DIRECCION` *(direcciones de destino de pedidos)*, `HISTORICO_ESTADO_PEDIDO` y estados de ámbito `PEDIDO`.
- **`entregas-service` (`:8082`):** Propietario de `DEPOSITO`, `DIRECCION` *(direcciones de depósitos)*, `VEHICULO`, `ENTREGA`, `PARADA`, `HISTORICO_ESTADO_ENTREGAS` y estados de ámbitos `ENTREGA`, `PARADA`, `VEHICULO`.
- **Referencias lógicas entre dominios:**
  - `PEDIDO.id_Deposito` referencia lógicamente a `DEPOSITO.id_Deposito` en `entregas-service`.
  - `PARADA.nro_Pedido` referencia lógicamente a `PEDIDO.nro_Pedido` en `pedidos-service` (sin restricción `UNIQUE` global, permitiendo conservar múltiples paradas históricas por pedido).
  - `PARADA.id_Direccion` identifica la dirección destino propiedad de `pedidos-service`, correspondiente a `PEDIDO.id_Direccion` y entregada en `PedidoResumenDTO`.

### 1.2. Matriz de Invocación ("Quién invoca a quién")

| Invocador | Receptor | Operación | Endpoint |
| :--- | :--- | :--- | :--- |
| `pedidos-service` | `entregas-service` | Validar depósito al crear/editar pedido | `GET /depositos/{idDeposito}` |
| `entregas-service` | `pedidos-service` | Consultar lote de pedidos para planificar | `GET /pedidos?ids={lista}` |
| `entregas-service` | `pedidos-service` | Consultar pedido individual (soporte / detalle) | `GET /pedidos/{id}` |
| `entregas-service` | `pedidos-service` | Notificar inicio de ruta de pedido | `PATCH /pedidos/{id}/inicio-ruta` |
| `entregas-service` | `pedidos-service` | Confirmar entrega exitosa de pedido | `PATCH /pedidos/{id}/entrega` |
| `entregas-service` | `pedidos-service` | Registrar intento fallido de pedido | `PATCH /pedidos/{id}/intento-fallido` |

### 1.3. DTOs Compartidos en `llegoya-commons`
Ubicados en el paquete `backend.llegoya.commons.dto`:
- **Base (alineados con `docs/DER.md` — T03):**
  - `DireccionDTO` (`idDireccion`, `calle`, `altura`, `piso`, `departamento`, `barrio`, `ciudad`, `provincia`, `codigoPostal`, `latitud`, `longitud`)
  - `DepositoDTO` (`idDeposito`, `nombre`, `activo`, `direccion`)
  - `PedidoResumenDTO` (`nroPedido`, `idDeposito`, `estado`, `peso`, `volumen`, `esFragil`, `direccionDestino`)
- **Planificación y comandos internos (T04):**
  - `PlanificarEntregaRequestDTO` (`idDeposito`, `codMatricula`, `pedidosIds`)
  - `ParadaPlanificadaDTO` (`codParada`, `nroPedido`, `orden`, `estado`, `direccionDestino`)
  - `EntregaPlanificadaResponseDTO` (`idEntrega`, `idDeposito`, `codMatricula`, `estado`, `fechaPlanificacion`, `paradas`)
  - `InicioRutaRequestDTO` (`idEntrega`, `codParada`)
  - `ConfirmarEntregaRequestDTO` (`idEntrega`, `codParada`, `fechaEntrega`)
  - `IntentoFallidoRequestDTO` (`idEntrega`, `codParada`, `motivo`, `fechaIntento`)
  - `ResultadoIntentoPedidoDTO` (`nroPedido`, `estado`, `cantIntentosFallidos`)
  - `ErrorResponseDTO` (`timestamp`, `status`, `error`, `code`, `message`, `path`, `correlationId`)

---

## 2. Catálogo de Endpoints Internos y Contrato de Planificación/Reserva

### 2.1. Validación de Depósito (`pedidos-service` → `entregas-service`)

| Operación | Método y Ruta | Roles aceptados | Propósito |
| :--- | :--- | :--- | :--- |
| Obtener depósito | `GET /depositos/{idDeposito}` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | Verificar existencia y `activo == true` al crear o editar un pedido (`POST /pedidos` / `PUT /pedidos/{id}`). |

**Respuesta esperada (`200 OK` — `DepositoDTO`):**
```json
{
  "idDeposito": 4,
  "nombre": "Centro Logístico demo Córdoba",
  "activo": true,
  "direccion": {
    "idDireccion": 10,
    "calle": "Colectora exterior de Avenida Circunvalación Agustín Tosco",
    "altura": 2750,
    "piso": null,
    "departamento": null,
    "barrio": null,
    "ciudad": "Córdoba",
    "provincia": "Córdoba",
    "codigoPostal": "X5014",
    "latitud": -31.33125,
    "longitud": -64.21419
  }
}
```

---

### 2.2. Consulta de Pedidos por Lote (`entregas-service` → `pedidos-service`)

La consulta por lote forma parte obligatoria del contrato interno para que `entregas-service` obtenga en una única invocación los datos comerciales y de destino de todos los pedidos candidatos a una entrega.

| Operación | Método y Ruta | Roles aceptados | Propósito |
| :--- | :--- | :--- | :--- |
| Consultar lote de pedidos | `GET /pedidos?ids=101,102` | `INTERNAL_SERVICE` (`entregas-service`) | Obtener en bloque `estado`, `idDeposito`, `peso`, `volumen`, `esFragil` y `direccionDestino` de cada pedido solicitado para validar RN06/RN07 y geocodificar. |
| Consultar pedido individual | `GET /pedidos/{id}` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | Consulta puntual de un pedido específico por su identificador. |

**Parámetros de entrada (`GET /pedidos?ids={lista}`):**
- `ids` *(Query Parameter obligatorio en consulta por lote)*: lista de enteros positivos separados por coma (ej. `ids=101,102`).
- Si el parámetro `ids` viene vacío (`?ids=`), contiene elementos no numéricos, valores `<= 0` o IDs duplicados: `pedidos-service` rechaza la solicitud con **`400 Bad Request`** (`code: "PARAMETRO_IDS_INVALIDO"`).

**Manejo de IDs inexistentes (política estricta *todo o nada*):**
- Si **uno o más** `nroPedido` incluidos en `ids` no existen en `pedidos-service`, el endpoint **no devuelve respuestas parciales**: rechaza toda la consulta con **`404 Not Found`** (`code: "PEDIDOS_NO_ENCONTRADOS"`), informando en el mensaje la lista exacta de IDs inexistentes (ej. `[999]`) para evitar planificaciones incompletas.

**Respuesta esperada (`200 OK` — `List<PedidoResumenDTO>`):**
```json
[
  {
    "nroPedido": 101,
    "idDeposito": 4,
    "estado": "PENDIENTE",
    "peso": 12.5,
    "volumen": 0.08,
    "esFragil": true,
    "direccionDestino": {
      "idDireccion": 88,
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
  },
  {
    "nroPedido": 102,
    "idDeposito": 4,
    "estado": "PENDIENTE",
    "peso": 8.0,
    "volumen": 0.05,
    "esFragil": false,
    "direccionDestino": {
      "idDireccion": 89,
      "calle": "Avenida Rafael Núñez",
      "altura": 4580,
      "piso": null,
      "departamento": null,
      "barrio": "Cerro de las Rosas",
      "ciudad": "Córdoba",
      "provincia": "Córdoba",
      "codigoPostal": "X5000",
      "latitud": -31.3659,
      "longitud": -64.2342
    }
  }
]
```

**Ejemplo de respuesta ante IDs inexistentes (`404 Not Found`):**
```json
{
  "timestamp": "2026-11-20T14:05:00Z",
  "status": 404,
  "error": "Not Found",
  "code": "PEDIDOS_NO_ENCONTRADOS",
  "message": "No existen pedidos registrados para los siguientes IDs: [999].",
  "path": "/pedidos?ids=101,999",
  "correlationId": "7c9e6679-7425-40de-944b-e07fc1f90ae7"
}
```

---

### 2.3. Contrato de Planificación y Reserva (`POST /entregas`)

#### Alcance en T04 respecto a la reserva de pedidos
`PEDIDO` no incorpora un estado `RESERVADO`; permanece en `PENDIENTE` hasta que la entrega inicia recorrido (`EN_RUTA`). No hay un endpoint de reserva en `pedidos-service`. Entregas registra en una sola transacción la entrega, el historial, las paradas y las reservas exclusivas de los pedidos y de la matrícula canónica. Mientras esté planificado, el pedido puede seguir modificándose o cancelándose en Pedidos, que no consulta esa reserva.

- **Endpoint:** `POST /entregas` (expuesto en `entregas-service` y enrutado por `api-gateway`)
- **Roles aceptados:** `OPERADOR_LOGISTICO`

**Request (`PlanificarEntregaRequestDTO`):**
```json
{
  "idDeposito": 4,
  "codMatricula": "AE123BC",
  "pedidosIds": [101, 102]
}
```
*Validaciones de entrada (`400 Bad Request`):* `idDeposito` obligatorio (`> 0`), `codMatricula` no vacía, `pedidosIds` no vacío y sin IDs duplicados.

**Response (`201 Created` — `EntregaPlanificadaResponseDTO`):**
```json
{
  "idEntrega": 70,
  "idDeposito": 4,
  "codMatricula": "AE123BC",
  "estado": "PLANIFICADO",
  "fechaPlanificacion": "2026-11-20T14:10:00Z",
  "paradas": [
    {
      "codParada": 501,
      "nroPedido": 102,
      "orden": 1,
      "estado": "PENDIENTE",
      "direccionDestino": {
        "idDireccion": 89,
        "calle": "Avenida Rafael Núñez",
        "altura": 4580,
        "piso": null,
        "departamento": null,
        "barrio": "Cerro de las Rosas",
        "ciudad": "Córdoba",
        "provincia": "Córdoba",
        "codigoPostal": "X5000",
        "latitud": -31.3659,
        "longitud": -64.2342
      }
    },
    {
      "codParada": 502,
      "nroPedido": 101,
      "orden": 2,
      "estado": "PENDIENTE",
      "direccionDestino": {
        "idDireccion": 88,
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
  ]
}
```

**Errores de `POST /entregas`:**

| Código HTTP | `code` | Motivo |
| :--- | :--- | :--- |
| `400 Bad Request` | `REQUEST_PLANIFICACION_INVALIDO` | Lista `pedidosIds` vacía/duplicada, matrícula nula o formato inválido. |
| `401 Unauthorized` | `NO_AUTENTICADO` | Token JWT ausente o expirado. |
| `403 Forbidden` | `ACCESO_DENEGADO` | Rol distinto de `OPERADOR_LOGISTICO` (ej. `REPARTIDOR`). |
| `404 Not Found` | `RECURSO_NO_ENCONTRADO` | Depósito, vehículo o alguno de los pedidos en `pedidosIds` no existe. |
| `409 Conflict` | `PEDIDO_YA_COMPROMETIDO` / `VEHICULO_NO_DISPONIBLE` | Algún pedido no está `PENDIENTE` o ya tiene una parada activa en otra entrega `PLANIFICADO`/`EN_CURSO` (**RN07**), o el vehículo no está `DISPONIBLE`. |
| `422 Unprocessable Entity` | `CAPACIDAD_EXCEDIDA` / `DEPOSITO_INCOMPATIBLE` / `CLIMA_ADVERSO` / `GEOCODIFICACION_FALLIDA` | Suma de peso o volumen supera la capacidad del vehículo (**RN06**), pedido pertenece a otro depósito (**RN07**), depósito inactivo, clima adverso (**RN02**) o dirección no geocodificable. |
| `503 Service Unavailable` | `SERVICIO_REMOTO_NO_DISPONIBLE` | Timeout o indisponibilidad de `pedidos-service`, Nominatim, OSRM u Open-Meteo. |

---

### 2.4. Comandos de Transición de Estado (`entregas-service` → `pedidos-service`)

Todos los comandos `PATCH` internos incluyen:
- `Authorization: Bearer <token_servicio>` (rol `INTERNAL_SERVICE`)
- `X-Correlation-Id: <uuid>`
- `X-Idempotency-Key: <clave_operacion>`

#### A. Iniciar ruta de pedido
- **Endpoint:** `PATCH /pedidos/{id}/inicio-ruta`
- **Payload (`InicioRutaRequestDTO`):**
  ```json
  {
    "idEntrega": 70,
    "codParada": 501
  }
  ```
- **Reglas en `pedidos-service`:**
  - Si `estado == PENDIENTE`: transiciona a `EN_RUTA`, registra en `HISTORICO_ESTADO_PEDIDO` y devuelve `200 OK`.
  - **Idempotencia:** Si ya está `EN_RUTA` asociado a `idEntrega = 70`, devuelve `200 OK` sin duplicar registro histórico.
  - En otro estado (`ENTREGADO`, `DEVUELTO`, `CANCELADO` o asignado a otra entrega): devuelve `409 Conflict`.

#### B. Confirmar entrega exitosa (RN03)
- **Endpoint:** `PATCH /pedidos/{id}/entrega`
- **Payload (`ConfirmarEntregaRequestDTO`):**
  ```json
  {
    "idEntrega": 70,
    "codParada": 501,
    "fechaEntrega": "2026-11-20T14:35:00Z"
  }
  ```
- **Reglas en `pedidos-service`:**
  - Si `estado == EN_RUTA`: transiciona a `ENTREGADO`, registra en `HISTORICO_ESTADO_PEDIDO` y devuelve `200 OK`.
  - **Idempotencia:** Un comando repetido con la misma clave y el mismo payload se reconoce sin duplicar el efecto. La fecha integra el payload.
  - En otro estado: devuelve `409 Conflict`.

**Límite del reenvío desde Entregas:** `entregas-service` genera `fechaEntrega` durante el request y no la persiste antes de llamar a Pedidos. Si Pedidos confirma y la respuesta se pierde antes del commit local, el siguiente request puede producir otra fecha con la misma clave; Pedidos rechazará el payload distinto con `409`. La fecha anterior no puede ser suministrada por el cliente de esta ruta.

#### C. Registrar intento fallido (RN01, RN04)
- **Endpoint:** `PATCH /pedidos/{id}/intento-fallido`
- **Payload (`IntentoFallidoRequestDTO`):**
  ```json
  {
    "idEntrega": 70,
    "codParada": 501,
    "motivo": "Domicilio cerrado, nadie responde",
    "fechaIntento": "2026-11-20T15:10:00Z"
  }
  ```
- `motivo` se normaliza con `trim` y admite entre 1 y 1000 caracteres. `fechaIntento` forma parte del payload idempotente y debe conservarse sin cambios en todos los reenvíos de la misma parada.
- **Clave de idempotencia:** `codParada` (`X-Idempotency-Key: parada-{codParada}-fallo`).
- **Reglas en `pedidos-service`:**
  1. Si `codParada` ya fue procesada con el mismo pedido, entrega, clave, motivo y `fechaIntento`: devuelve `200 OK` con el estado actual del pedido **sin incrementar** `cant_Intentos_Fallidos`. Si algún campo difiere, devuelve `409 Conflict` y conserva el comando aplicado.
  2. Si `codParada` es nueva y `estado == EN_RUTA`:
     - Incrementa `cant_Intentos_Fallidos = cant_Intentos_Fallidos + 1`.
     - Marca `codParada` como procesada.
     - Si `cant_Intentos_Fallidos < 3`: pasa el pedido a **`PENDIENTE`**.
     - Si `cant_Intentos_Fallidos >= 3`: pasa el pedido a **`DEVUELTO`**.
     - Registra el cambio en `HISTORICO_ESTADO_PEDIDO`.
     - Devuelve `200 OK` (`ResultadoIntentoPedidoDTO`):
       ```json
       {
         "nroPedido": 101,
         "estado": "DEVUELTO",
         "cantIntentosFallidos": 3
       }
       ```
  3. Si `estado` es `DEVUELTO`, `CANCELADO` o `ENTREGADO` (y no es reintento de esa `codParada`): devuelve `409 Conflict`.

---

### 2.5. Códigos HTTP y Formato Estándar de Errores

| Código HTTP | Significado | Cuándo se devuelve |
| :--- | :--- | :--- |
| `200 OK` | Éxito | Consulta resuelta o transición aplicada (incluye reintentos idempotentes). |
| `201 Created` | Recurso creado | Planificación de entrega confirmada (`POST /entregas`). |
| `400 Bad Request` | Payload o parámetro inválido | Campos obligatorios nulos, `ids` malformado/duplicado o `motivo` vacío en fallo. |
| `401 Unauthorized` | No autenticado | Falta header `Authorization` o el token JWT expiró. |
| `403 Forbidden` | Sin permisos | El token no posee el rol `INTERNAL_SERVICE` u `OPERADOR_LOGISTICO`. |
| `404 Not Found` | Recurso inexistente | `idDeposito`, `codMatricula` o uno o más `nroPedido` no existen en el microservicio propietario. |
| `409 Conflict` | Estado incompatible | Transición inválida (ej. pedido ya `DEVUELTO` o `ENTREGADO`) o pedido ya comprometido en otra entrega activa. |
| `422 Unprocessable Entity` | Regla de negocio incumplida | Depósito inactivo (`activo == false`), capacidad excedida (**RN06**), depósito distinto (**RN07**) o clima adverso (**RN02**). |
| `503 Service Unavailable` | Servicio no disponible | Timeout o caída del microservicio remoto o proveedor externo tras agotar reintentos. |

**Ejemplo de respuesta de error (`409 Conflict`):**
```json
{
  "timestamp": "2026-11-20T15:10:00Z",
  "status": 409,
  "error": "Conflict",
  "code": "TRANSICION_ESTADO_INVALIDA",
  "message": "El pedido 101 se encuentra en estado DEVUELTO y no admite inicio de ruta.",
  "path": "/pedidos/101/inicio-ruta",
  "correlationId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d"
}
```

---

## 3. Orden de Ejecución en Flujos Distribuidos

### 3.1. Planificación y Reserva (`POST /entregas`)
1. `entregas-service` valida el request (`PlanificarEntregaRequestDTO`) y verifica que `VEHICULO` esté `DISPONIBLE` y pertenezca al `idDeposito` indicado.
2. Invoca el endpoint obligatorio por lote `GET /pedidos?ids=...` en `pedidos-service`.
3. Valida: existencia de todos los IDs, estado `PENDIENTE`, mismo `id_Deposito` que el vehículo (**RN07**), ausencia de paradas activas en entregas `PLANIFICADO`/`EN_CURSO` (**RN07**) y suma de `peso`/`volumen` dentro de la capacidad del vehículo (**RN06**).
4. Usa coordenadas provistas; solo intenta geocodificar las direcciones incompletas si Nominatim está habilitado. Calcula la ruta con OSRM y consulta Open-Meteo (**RN02**).
5. Persiste localmente en transacción `ENTREGA` (`PLANIFICADO`) y `PARADA`s (`PENDIENTE`), almacenando en cada parada el `nro_Pedido`, el `id_Direccion` de destino tomado de `PEDIDO.id_Direccion` (`direccionDestino.idDireccion`) y su `orden` de visita, y adquiere las reservas de vehículo y pedidos.

### 3.2. Inicio de Entrega (`PATCH /entregas/{id}/inicio`)
1. `entregas-service` verifica `ENTREGA == PLANIFICADO` y `VEHICULO == DISPONIBLE`.
2. Invoca `PATCH /pedidos/{id}/inicio-ruta` para cada parada.
3. **Solo cuando todos responden `200 OK`**, actualiza localmente `ENTREGA -> EN_CURSO` y `VEHICULO -> EN_VIAJE`.

### 3.3. Resolución de Parada (`PATCH /paradas/{id}/entrega` o `/fallo`)
1. `entregas-service` verifica `PARADA == PENDIENTE` y `ENTREGA == EN_CURSO` (y, para el fallo, motivo normalizado de hasta 1000 caracteres).
2. Para `/fallo`, persiste la intención original y una fila en `entregas.intento_fallido_pendiente` antes de invocar Pedidos. La fila contiene el payload y la clave `parada-{codParada}-fallo`; hay una única operación durable por parada (`cod_parada` y clave tienen restricciones únicas).
3. Invoca `PATCH /pedidos/{id}/entrega` o `PATCH /pedidos/{id}/intento-fallido`. Los reenvíos T35 reutilizan la misma clave y el mismo payload; no regeneran la fecha ni el motivo.
4. Solo tras recibir `2xx`, actualiza localmente `PARADA -> ENTREGADA` (o `FALLIDA`) y marca el comando durable como `COMPLETED`. Si Pedidos no responde, la parada queda `PENDIENTE`, el comando se agenda para reintento y la solicitud recibe `503`.
5. El worker programado reclama comandos vencidos con lease, aplica backoff y reenvía el comando. La idempotencia de Pedidos impide duplicar el efecto si la respuesta anterior se perdió. Los errores de negocio definitivos quedan `FAILED`; una operación `PROCESSING` se recupera cuando vence su lease.
6. Para una operación ya confirmada, repetir la solicitud con el mismo contenido devuelve el estado vigente sin volver a incrementar el contador; un contenido distinto para la misma parada se rechaza con `409`.

---

## 4. Manejo de Fallas Parciales y Resiliencia

| Escenario de Falla | Mecanismo de Protección y Recuperación |
| :--- | :--- |
| **`pedidos-service` no responde al planificar (`POST /entregas`)** | Timeouts acotados (`connectTimeout = 2s`, `readTimeout = 5s`). No se persiste ninguna entrega ni parada; retorna `503 Service Unavailable`. |
| **Falla parcial al iniciar recorrido (`PATCH /entregas/{id}/inicio`)** | Si falla la llamada en el segundo pedido, `entregas-service` mantiene `ENTREGA` en `PLANIFICADO` y `VEHICULO` en `DISPONIBLE`. Al reintentar el inicio, el primer pedido responde `200 OK` por idempotencia y se completa el segundo. |
| **Corte de red al resolver una parada** | Para `/fallo`, `entregas-service` conserva el comando en `intento_fallido_pendiente`, responde `503` y lo reintenta en segundo plano con la misma clave y payload. Pedidos deduplica el efecto y no duplica `cant_Intentos_Fallidos`. Para los demás comandos, aplican las limitaciones descritas en [Idempotencia y manejo de resultados inciertos](IDEMPOTENCIA_Y_RECUPERACION.md). |
| **Planificación concurrente del mismo pedido o vehículo** | La planificación perdedora se revierte y devuelve HTTP 409 con `PEDIDO_YA_COMPROMETIDO` o `VEHICULO_NO_DISPONIBLE`. |
