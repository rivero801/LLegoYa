# Contratos de Colaboración Interna y Manejo de Fallas (`entregas-service` ↔ `pedidos-service`)

Este documento define el protocolo de comunicación REST sincrónica entre **`entregas-service`** (`http://localhost:8082`) y **`pedidos-service`** (`http://localhost:8081`), respetando los atributos, propiedad de dominio y DTOs definidos en `docs/DER.md`, la idempotencia en reintentos y la recuperación ante fallas parciales.

---

## 1. Propiedad de Datos, Referencias Lógicas y DTOs (`llegoya-commons`)

### 1.1. Dueños de Entidades en `llegoya_db` (`docs/DER.md`)
Si bien la persistencia reside en una única base de datos (`llegoya_db`), cada microservicio es dueño exclusivo de su dominio funcional y administra sus propias entidades únicamente a través de su API (sin acceso directo a tablas ajenas):
- **`pedidos-service` (`:8081`):** Propietario de `PEDIDO`, `DIRECCION` *(direcciones de destino de pedidos)*, `HISTORICO_ESTADO_PEDIDO` y estados de ámbito `PEDIDO`.
- **`entregas-service` (`:8082`):** Propietario de `DEPOSITO`, `DIRECCION` *(direcciones de depósitos)*, `VEHICULO`, `ENTREGA`, `PARADA`, `HISTORICO_ESTADO_ENTREGAS` y estados de ámbitos `ENTREGA`, `PARADA`, `VEHICULO`.
- **Referencias lógicas entre dominios:**
  - `PEDIDO.id_Deposito` referencia lógicamente a `DEPOSITO.id_Deposito` en `entregas-service`.
  - `PARADA.nro_Pedido` referencia lógicamente a `PEDIDO.nro_Pedido` en `pedidos-service` (sin restricción `UNIQUE` global, permitiendo conservar múltiples paradas históricas por pedido) y registra además el `id_Direccion` de destino del pedido.

### 1.2. Matriz de Invocación ("Quién invoca a quién")

| Invocador | Receptor | Operación | Endpoint |
| :--- | :--- | :--- | :--- |
| `pedidos-service` | `entregas-service` | Validar depósito al crear/editar pedido | `GET /depositos/{idDeposito}` |
| `entregas-service` | `pedidos-service` | Consultar pedidos (unitario o lote) para planificar | `GET /pedidos/{id}` / `GET /pedidos?ids={lista}` |
| `entregas-service` | `pedidos-service` | Notificar inicio de ruta de pedido | `PATCH /pedidos/{id}/inicio-ruta` |
| `entregas-service` | `pedidos-service` | Confirmar entrega exitosa de pedido | `PATCH /pedidos/{id}/entrega` |
| `entregas-service` | `pedidos-service` | Registrar intento fallido de pedido | `PATCH /pedidos/{id}/intento-fallido` |

### 1.3. DTOs Compartidos en `llegoya-commons`
Ubicados en el paquete `backend.llegoya.commons.dto`:
- **Base (alineados con `docs/DER.md` — T03):**
  - `DireccionDTO` (`idDireccion`, `calle`, `altura`, `piso`, `departamento`, `barrio`, `ciudad`, `provincia`, `codigoPostal`, `latitud`, `longitud`)
  - `DepositoDTO` (`idDeposito`, `nombre`, `activo`, `direccion`)
  - `PedidoResumenDTO` (`nroPedido`, `idDeposito`, `estado`, `peso`, `volumen`, `esFragil`, `direccionDestino`)
- **Comandos y respuestas internas (T04):**
  - `InicioRutaRequestDTO` (`idEntrega`, `codParada`)
  - `ConfirmarEntregaRequestDTO` (`idEntrega`, `codParada`, `fechaEntrega`)
  - `IntentoFallidoRequestDTO` (`idEntrega`, `codParada`, `motivo`, `fechaIntento`)
  - `ResultadoIntentoPedidoDTO` (`nroPedido`, `estado`, `cantIntentosFallidos`)
  - `ErrorResponseDTO` (`timestamp`, `status`, `error`, `code`, `message`, `path`, `correlationId`)

---

## 2. Catálogo de Endpoints Internos

### 2.1. Validación de Depósito (`pedidos-service` → `entregas-service`)

| Operación | Método y Ruta | Roles aceptados | Propósito |
| :--- | :--- | :--- | :--- |
| Obtener depósito | `GET /depositos/{idDeposito}` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | Verificar existencia y `activo == true` al crear o editar un pedido (`POST /pedidos` / `PUT /pedidos/{id}`). |

**Respuesta esperada (`200 OK` — `DepositoDTO`):**
```json
{
  "idDeposito": 4,
  "nombre": "Depósito Central Córdoba",
  "activo": true,
  "direccion": {
    "idDireccion": 10,
    "calle": "Av. Colón",
    "altura": 1250,
    "piso": null,
    "departamento": null,
    "barrio": "Alberdi",
    "ciudad": "Córdoba",
    "provincia": "Córdoba",
    "codigoPostal": "X5000",
    "latitud": -31.4125,
    "longitud": -64.1982
  }
}
```

---

### 2.2. Consulta de Pedidos por Lote y Validación para Reserva (`entregas-service` → `pedidos-service`)

| Operación | Método y Ruta | Roles aceptados | Propósito |
| :--- | :--- | :--- | :--- |
| Consultar pedido individual | `GET /pedidos/{id}` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | Obtener `estado`, `idDeposito`, `peso`, `volumen`, `esFragil` y `direccionDestino` para validar RN06/RN07 y geocodificar. |
| Consultar lote de pedidos | `GET /pedidos?ids=101,102` *(opcional)* | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | Variante de consulta en bloque para reducir round-trips HTTP al planificar entregas con múltiples pedidos. |

> **Nota sobre reserva de pedidos:** `PEDIDO` no incorpora un estado intermedio `RESERVADO`; permanece en `PENDIENTE` hasta que la entrega inicia ruta (`EN_RUTA`). Durante `POST /entregas`, `entregas-service` consulta y valida los pedidos en `pedidos-service` y materializa la reserva transaccionalmente en su propia base creando la `ENTREGA` (`PLANIFICADO`) y las `PARADA`s (`PENDIENTE`) con `nro_Pedido` e `id_Direccion` (`direccionDestino.idDireccion`), bloqueando por **RN07** que un `nro_Pedido` con parada pendiente pueda incluirse en otra entrega activa.

**Respuesta esperada (`200 OK` — `PedidoResumenDTO`):**
```json
{
  "nroPedido": 101,
  "idDeposito": 4,
  "estado": "PENDIENTE",
  "peso": 12.5,
  "volumen": 0.08,
  "esFragil": true,
  "direccionDestino": {
    "idDireccion": 88,
    "calle": "Av. Rafael Núñez",
    "altura": 4320,
    "piso": null,
    "departamento": null,
    "barrio": "Cerro de las Rosas",
    "ciudad": "Córdoba",
    "provincia": "Córdoba",
    "codigoPostal": "X5009",
    "latitud": null,
    "longitud": null
  }
}
```

---

### 2.3. Comandos de Transición de Estado (`entregas-service` → `pedidos-service`)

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
  - **Idempotencia:** Si ya está `ENTREGADO`, devuelve `200 OK` sin error.
  - En otro estado: devuelve `409 Conflict`.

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
- **Clave de idempotencia:** `codParada` (`X-Idempotency-Key: parada-{codParada}-fallo`).
- **Reglas en `pedidos-service`:**
  1. Si `codParada` ya fue procesada previamente: devuelve `200 OK` con el estado actual del pedido **sin incrementar** `cant_Intentos_Fallidos`.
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

### 2.4. Códigos HTTP y Formato Estándar de Errores

| Código HTTP | Significado | Cuándo se devuelve |
| :--- | :--- | :--- |
| `200 OK` | Éxito | Consulta resuelta o transición aplicada (incluye reintentos idempotentes). |
| `400 Bad Request` | Payload inválido | Campos obligatorios nulos, formato inválido o `motivo` vacío en fallo. |
| `401 Unauthorized` | No autenticado | Falta header `Authorization` o el token JWT expiró. |
| `403 Forbidden` | Sin permisos | El token no posee el rol `INTERNAL_SERVICE` u `OPERADOR_LOGISTICO`. |
| `404 Not Found` | Recurso inexistente | `idDeposito` o `nroPedido` no existe en el microservicio propietario. |
| `409 Conflict` | Estado incompatible | Transición inválida (ej. pedido ya `DEVUELTO` o `ENTREGADO`) o pedido ya comprometido en otra entrega activa. |
| `422 Unprocessable Entity` | Regla de negocio incumplida | Depósito inactivo (`activo == false`) o pedido perteneciente a otro depósito (**RN07**). |
| `503 Service Unavailable` | Servicio no disponible | Timeout o caída del microservicio remoto tras agotar reintentos. |

**Ejemplo de respuesta de error (`404 Not Found`):**
```json
{
  "timestamp": "2026-11-20T14:00:00Z",
  "status": 404,
  "error": "Not Found",
  "code": "PEDIDO_NO_ENCONTRADO",
  "message": "No existe un pedido registrado con nroPedido = 999.",
  "path": "/pedidos/999",
  "correlationId": "4f8a12c0-19b2-4e7d-8a11-7c3e90d4b210"
}
```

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

### 3.1. Planificación (`POST /entregas`)
1. `entregas-service` valida que `VEHICULO` esté `DISPONIBLE` y pertenezca al depósito origen.
2. Consulta `GET /pedidos/{id}` (o `GET /pedidos?ids=...`) por cada pedido incluido en el lote.
3. Valida: estado `PENDIENTE`, mismo `id_Deposito` que el vehículo (**RN07**), ausencia de paradas activas en entregas `PLANIFICADO`/`EN_CURSO` (**RN07**) y suma de `peso`/`volumen` dentro de la capacidad del vehículo (**RN06**).
4. Geocodifica direcciones (`direccionDestino` con Nominatim), calcula ruta óptima (OSRM) y verifica clima apto (Open-Meteo, **RN02**).
5. Persiste localmente `ENTREGA` (`PLANIFICADO`) y `PARADA`s (`PENDIENTE`), almacenando en cada parada el `nro_Pedido`, el `id_Direccion` de destino (`direccionDestino.idDireccion`) y su `orden` de visita.

### 3.2. Inicio de Entrega (`PATCH /entregas/{id}/inicio`)
1. `entregas-service` verifica `ENTREGA == PLANIFICADO` y `VEHICULO == DISPONIBLE`.
2. Invoca `PATCH /pedidos/{id}/inicio-ruta` para cada parada.
3. **Solo cuando todos responden `200 OK`**, actualiza localmente `ENTREGA -> EN_CURSO` y `VEHICULO -> EN_VIAJE`.

### 3.3. Resolución de Parada (`PATCH /paradas/{id}/entrega` o `/fallo`)
1. `entregas-service` verifica `PARADA == PENDIENTE` y `ENTREGA == EN_CURSO` (y `motivo` no vacío en caso de fallo).
2. Invoca **primero** `PATCH /pedidos/{id}/entrega` o `PATCH /pedidos/{id}/intento-fallido` (con `codParada` como clave idempotente).
3. **Solo tras recibir `200 OK`**, actualiza localmente `PARADA -> ENTREGADA` (o `FALLIDA`).

---

## 4. Manejo de Fallas Parciales y Resiliencia

| Escenario de Falla | Mecanismo de Protección y Recuperación |
| :--- | :--- |
| **`pedidos-service` no responde al planificar (`POST /entregas`)** | Timeouts acotados (`connectTimeout = 2s`, `readTimeout = 5s`). No se persiste ninguna entrega ni parada; retorna `503 Service Unavailable`. |
| **Falla parcial al iniciar recorrido (`PATCH /entregas/{id}/inicio`)** | Si falla la llamada en el segundo pedido, `entregas-service` mantiene `ENTREGA` en `PLANIFICADO` y `VEHICULO` en `DISPONIBLE`. Al reintentar el inicio, el primer pedido responde `200 OK` por idempotencia y se completa el segundo. |
| **Corte de red al resolver parada (`PATCH /paradas/{id}/...`)** | `entregas-service` ejecuta hasta **2 reintentos** con backoff corto (`300 ms`, `600 ms`) usando la misma clave `codParada`. Si persiste el fallo, la parada queda en `PENDIENTE` y devuelve `503 Service Unavailable` al repartidor. Si `pedidos-service` ya había procesado el intento antes del corte, el reintento posterior es idempotente y no duplica `cant_Intentos_Fallidos`. |
| **Planificación concurrente del mismo pedido** | Validación transaccional en `entregas-service` antes de insertar paradas: si `nro_Pedido` ya figura en una entrega `PLANIFICADO` o `EN_CURSO`, rechaza la segunda solicitud con `409 Conflict`. |
