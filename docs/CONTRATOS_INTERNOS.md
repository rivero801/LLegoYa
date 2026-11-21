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
  - `InicioRutaRequestDTO` (`idOperacion`, `idEntrega`, `codParada`)
  - `ConfirmarEntregaRequestDTO` (`idOperacion`, `idEntrega`, `codParada`, `fechaEntrega`)
  - `IntentoFallidoRequestDTO` (`idOperacion`, `idEntrega`, `codParada`, `motivo`, `fechaIntento`)
  - `ResultadoComandoPedidoDTO` (`idOperacion`, `nroPedido`, `estado`, `cantIntentosFallidos`, `reintentoDetectado`)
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

### 2.2. Consulta de Pedidos por Lote (`entregas-service` → `pedidos-service`)

La consulta por lote forma parte obligatoria del contrato interno para que `entregas-service` obtenga en una única invocación los datos comerciales y de destino de todos los pedidos candidatos a una entrega.

| Operación | Método y Ruta | Roles aceptados | Propósito |
| :--- | :--- | :--- | :--- |
| Consultar lote de pedidos | `GET /pedidos?ids=101,102` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | Obtener en bloque `estado`, `idDeposito`, `peso`, `volumen`, `esFragil` y `direccionDestino` de cada pedido solicitado para validar RN06/RN07 y geocodificar. |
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
      "calle": "Bv. San Juan",
      "altura": 650,
      "piso": "3",
      "departamento": "B",
      "barrio": "Nueva Córdoba",
      "ciudad": "Córdoba",
      "provincia": "Córdoba",
      "codigoPostal": "X5000",
      "latitud": null,
      "longitud": null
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
`PEDIDO` no incorpora un estado intermedio `RESERVADO` en `pedidos-service`; permanece en `PENDIENTE` hasta que la entrega inicia recorrido (`EN_RUTA`). Por lo tanto, **no existe un endpoint separado de reserva en `pedidos-service`**. La reserva se materializa atómicamente en `entregas-service` durante **`POST /entregas`** al persistir la `ENTREGA` en estado `PLANIFICADO` y crear sus `PARADA`s en `PENDIENTE` con `nro_Pedido` e `id_Direccion`, bloqueando por **RN07** que cualquiera de esos pedidos pueda volver a planificarse en otra entrega activa.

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
        "calle": "Bv. San Juan",
        "altura": 650,
        "piso": "3",
        "departamento": "B",
        "barrio": "Nueva Córdoba",
        "ciudad": "Córdoba",
        "provincia": "Córdoba",
        "codigoPostal": "X5000",
        "latitud": -31.4201,
        "longitud": -64.1888
      }
    },
    {
      "codParada": 502,
      "nroPedido": 101,
      "orden": 2,
      "estado": "PENDIENTE",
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

### 2.4. Comandos de Transición de Estado e Idempotencia Unificada (`entregas-service` → `pedidos-service`)

#### Protocolo único de `idOperacion`
Todos los comandos `PATCH` de transición entre microservicios utilizan un identificador único de operación (`idOperacion`) para garantizar idempotencia uniforme ante reintentos de red o recuperación de fallas parciales:

1. **Generación determinística (en `entregas-service`):**
   - **Inicio de ruta:** `OP-INICIO-{idEntrega}-{codParada}` (ej. `OP-INICIO-70-501`)
   - **Confirmación de entrega:** `OP-ENTREGA-{idEntrega}-{codParada}` (ej. `OP-ENTREGA-70-501`)
   - **Intento fallido:** `OP-FALLO-{idEntrega}-{codParada}` (ej. `OP-FALLO-70-501`)
   Al derivarse de claves inmutables de la operación (`idEntrega` y `codParada`, siendo `codParada` única por intento de parada), todo reintento automático o manual de un mismo paso produce exactamente el mismo `idOperacion`.
2. **Propagación:**
   - `entregas-service` envía `idOperacion` tanto en el encabezado `X-Idempotency-Key: <idOperacion>` como en el campo `idOperacion` del JSON de solicitud.
   - Si falta `idOperacion` o no coincide entre cabecera y cuerpo, `pedidos-service` responde `400 Bad Request` (`code: "ID_OPERACION_INVALIDO"`).
   - Cada solicitud incluye además `Authorization: Bearer <token_servicio>` (rol `INTERNAL_SERVICE`) y `X-Correlation-Id: <uuid>`.
3. **Detección de reintentos (en `pedidos-service`):**
   - `pedidos-service` registra cada `idOperacion` aplicado exitosamente (`OPERACION_PROCESADA` con `id_Operacion` como PK única, `nro_Pedido`, `comando`, `estado_Resultante` y `fecha_Procesamiento`) dentro de la **misma transacción local** que actualiza el pedido y `HISTORICO_ESTADO_PEDIDO`.
   - **Si `idOperacion` ya fue procesado:** `pedidos-service` reconoce el reintento, no re-ejecuta la transición, no duplica registros en `HISTORICO_ESTADO_PEDIDO`, no vuelve a incrementar `cant_Intentos_Fallidos` y devuelve **`200 OK`** (`ResultadoComandoPedidoDTO` con `"reintentoDetectado": true`). Si el mismo `idOperacion` se envía sobre otro `nroPedido` o comando distinto, responde `409 Conflict` (`code: "ID_OPERACION_CONFLICTO"`).
   - **Si `idOperacion` es nuevo:** valida el estado vigente del pedido (`PENDIENTE` para `inicio-ruta`; `EN_RUTA` para `entrega` e `intento-fallido`). Si el estado no admite la transición, responde `409 Conflict` (`code: "TRANSICION_ESTADO_INVALIDA"`) sin marcar `idOperacion` como procesado.

---

#### A. Iniciar ruta de pedido
- **Endpoint:** `PATCH /pedidos/{id}/inicio-ruta`
- **Headers:** `X-Idempotency-Key: OP-INICIO-70-501`
- **Payload (`InicioRutaRequestDTO`):**
  ```json
  {
    "idOperacion": "OP-INICIO-70-501",
    "idEntrega": 70,
    "codParada": 501
  }
  ```
- **Reglas en `pedidos-service`:**
  - **Reintento (`idOperacion` ya registrado para `nroPedido`):** devuelve `200 OK` (`"reintentoDetectado": true`) sin duplicar registro en `HISTORICO_ESTADO_PEDIDO`.
  - **Primera ejecución (`idOperacion` nuevo):** si `estado == PENDIENTE`, transiciona a `EN_RUTA`, registra en `HISTORICO_ESTADO_PEDIDO`, persiste `idOperacion` y devuelve `200 OK` (`ResultadoComandoPedidoDTO`). En cualquier otro estado (`EN_RUTA` de otra entrega, `ENTREGADO`, `DEVUELTO`, `CANCELADO`), devuelve `409 Conflict`.

#### B. Confirmar entrega exitosa (RN03)
- **Endpoint:** `PATCH /pedidos/{id}/entrega`
- **Headers:** `X-Idempotency-Key: OP-ENTREGA-70-501`
- **Payload (`ConfirmarEntregaRequestDTO`):**
  ```json
  {
    "idOperacion": "OP-ENTREGA-70-501",
    "idEntrega": 70,
    "codParada": 501,
    "fechaEntrega": "2026-11-20T14:35:00Z"
  }
  ```
- **Reglas en `pedidos-service`:**
  - **Reintento (`idOperacion` ya registrado para `nroPedido`):** devuelve `200 OK` (`"reintentoDetectado": true`) con el estado `ENTREGADO` sin duplicar historial.
  - **Primera ejecución (`idOperacion` nuevo):** si `estado == EN_RUTA`, transiciona a `ENTREGADO`, registra en `HISTORICO_ESTADO_PEDIDO`, persiste `idOperacion` y devuelve `200 OK` (`ResultadoComandoPedidoDTO`). En cualquier otro estado, devuelve `409 Conflict`.

#### C. Registrar intento fallido (RN01, RN04)
- **Endpoint:** `PATCH /pedidos/{id}/intento-fallido`
- **Headers:** `X-Idempotency-Key: OP-FALLO-70-501`
- **Payload (`IntentoFallidoRequestDTO`):**
  ```json
  {
    "idOperacion": "OP-FALLO-70-501",
    "idEntrega": 70,
    "codParada": 501,
    "motivo": "Domicilio cerrado, nadie responde",
    "fechaIntento": "2026-11-20T15:10:00Z"
  }
  ```
- **Reglas en `pedidos-service`:**
  - **Reintento (`idOperacion` ya registrado para `nroPedido`):** devuelve `200 OK` (`ResultadoComandoPedidoDTO` con `"reintentoDetectado": true`) sin incrementar `cant_Intentos_Fallidos` ni duplicar historial.
  - **Primera ejecución (`idOperacion` nuevo):** si `estado == EN_RUTA`:
    1. Incrementa `cant_Intentos_Fallidos = cant_Intentos_Fallidos + 1`.
    2. Si `cant_Intentos_Fallidos < 3`: pasa el pedido a **`PENDIENTE`**.
    3. Si `cant_Intentos_Fallidos >= 3`: pasa el pedido a **`DEVUELTO`**.
    4. Registra el cambio en `HISTORICO_ESTADO_PEDIDO`, persiste `idOperacion` en `OPERACION_PROCESADA` y devuelve `200 OK` (`ResultadoComandoPedidoDTO`):
       ```json
       {
         "idOperacion": "OP-FALLO-70-501",
         "nroPedido": 101,
         "estado": "DEVUELTO",
         "cantIntentosFallidos": 3,
         "reintentoDetectado": false
       }
       ```
  - **Estado incompatible:** si `estado` no es `EN_RUTA` (`PENDIENTE`, `DEVUELTO`, `CANCELADO`, `ENTREGADO`) ante un `idOperacion` nuevo, devuelve `409 Conflict`.

---

### 2.5. Códigos HTTP y Formato Estándar de Errores

| Código HTTP | Significado | Cuándo se devuelve |
| :--- | :--- | :--- |
| `200 OK` | Éxito | Consulta resuelta o transición aplicada (incluye reintentos idempotentes). |
| `201 Created` | Recurso creado | Planificación de entrega confirmada (`POST /entregas`). |
| `400 Bad Request` | Payload o parámetro inválido | Campos obligatorios nulos, `ids` malformado/duplicado, `idOperacion` ausente o inconsistente entre header y body, o `motivo` vacío en fallo. |
| `401 Unauthorized` | No autenticado | Falta header `Authorization` o el token JWT expiró. |
| `403 Forbidden` | Sin permisos | El token no posee el rol `INTERNAL_SERVICE` u `OPERADOR_LOGISTICO`. |
| `404 Not Found` | Recurso inexistente | `idDeposito`, `codMatricula` o uno o más `nroPedido` no existen en el microservicio propietario. |
| `409 Conflict` | Estado incompatible | Transición inválida (ej. pedido ya `DEVUELTO` o `ENTREGADO`), reutilización conflictiva de `idOperacion` o pedido ya comprometido en otra entrega activa. |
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
4. Geocodifica direcciones (`direccionDestino` con Nominatim), calcula ruta óptima (OSRM) y verifica clima apto (Open-Meteo, **RN02**).
5. Persiste localmente en transacción `ENTREGA` (`PLANIFICADO`) y `PARADA`s (`PENDIENTE`), almacenando en cada parada el `nro_Pedido`, el `id_Direccion` de destino (`direccionDestino.idDireccion`) y su `orden` de visita, materializando así la reserva.

### 3.2. Inicio de Entrega (`PATCH /entregas/{id}/inicio`)
1. `entregas-service` verifica `ENTREGA == PLANIFICADO` y `VEHICULO == DISPONIBLE`.
2. Genera `idOperacion = OP-INICIO-{idEntrega}-{codParada}` para cada parada e invoca `PATCH /pedidos/{id}/inicio-ruta` propagándolo en `X-Idempotency-Key` y en el payload.
3. **Solo cuando todos responden `200 OK`**, actualiza localmente `ENTREGA -> EN_CURSO` y `VEHICULO -> EN_VIAJE`.

### 3.3. Resolución de Parada (`PATCH /paradas/{id}/entrega` o `/fallo`)
1. `entregas-service` verifica `PARADA == PENDIENTE` y `ENTREGA == EN_CURSO` (y `motivo` no vacío en caso de fallo).
2. Genera `idOperacion = OP-ENTREGA-{idEntrega}-{codParada}` (o `OP-FALLO-{idEntrega}-{codParada}`) e invoca **primero** `PATCH /pedidos/{id}/entrega` o `PATCH /pedidos/{id}/intento-fallido`.
3. **Solo tras recibir `200 OK`**, actualiza localmente `PARADA -> ENTREGADA` (o `FALLIDA`).

---

## 4. Manejo de Fallas Parciales y Resiliencia

| Escenario de Falla | Mecanismo de Protección y Recuperación |
| :--- | :--- |
| **`pedidos-service` no responde al planificar (`POST /entregas`)** | Timeouts acotados (`connectTimeout = 2s`, `readTimeout = 5s`). No se persiste ninguna entrega ni parada; retorna `503 Service Unavailable`. |
| **Falla parcial al iniciar recorrido (`PATCH /entregas/{id}/inicio`)** | `entregas-service` ejecuta hasta **2 reintentos** (`300 ms`, `600 ms`) por pedido con su `idOperacion` (`OP-INICIO-{idEntrega}-{codParada}`). Si un pedido sigue fallando, `ENTREGA` permanece en `PLANIFICADO` y `VEHICULO` en `DISPONIBLE`. Al reintentar `PATCH /entregas/{id}/inicio`, los pedidos ya iniciados reconocen su `idOperacion` (`reintentoDetectado: true`) y responden `200 OK` sin duplicar historial, completando únicamente los pendientes. |
| **Corte de red al resolver parada (`PATCH /paradas/{id}/entrega` o `/fallo`)** | `entregas-service` ejecuta hasta **2 reintentos** con backoff corto (`300 ms`, `600 ms`) propagando exactamente el mismo `idOperacion` (`OP-ENTREGA-{idEntrega}-{codParada}` o `OP-FALLO-{idEntrega}-{codParada}`). Si persiste el fallo, la parada queda en `PENDIENTE` y devuelve `503 Service Unavailable` al repartidor. Al reintentar la acción, se envía el mismo `idOperacion`: si `pedidos-service` ya había procesado la operación antes del corte, devuelve `200 OK` idempotente (sin volver a sumar `cant_Intentos_Fallidos`) y `entregas-service` actualiza la parada a `ENTREGADA` o `FALLIDA`. |
| **Planificación concurrente del mismo pedido** | Validación transaccional en `entregas-service` antes de insertar paradas: si `nro_Pedido` ya figura en una entrega `PLANIFICADO` o `EN_CURSO`, rechaza la segunda solicitud con `409 Conflict`. |