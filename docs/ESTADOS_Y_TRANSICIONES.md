# Máquinas de Estados y Transiciones — LlegoYa

Este documento unifica las máquinas de estados, transiciones válidas, validaciones de negocio e historial de cambios de las entidades principales del sistema (**Pedido**, **Entrega**, **Parada** y **Vehículo**), alineando el modelo con el DER del repositorio (`docs/DER.md`) y la arquitectura de microservicios del Grupo 75 (`pedidos-service` en `:8081`, `entregas-service` en `:8082`, `api-gateway` en `:8080`).

---

## 1. Decisiones transversales de diseño

- **Implementación en capa de servicio:** Las transiciones se validan mediante estructuras condicionales explícitas (`if/else` o `switch`) en la capa `@Service` del microservicio propietario de cada entidad, verificando el estado actual antes de persistir el cambio (sin patrón *State*).
- **Catálogo de estados (`ESTADO` con `ambito`):** Conforme a `docs/DER.md`, cada estado pertenece a un ámbito (`PEDIDO`, `ENTREGA`, `PARADA`, `VEHICULO`).
- **Trazabilidad y determinación del estado vigente (`docs/DER.md`):**
  - `VEHICULO` y `PARADA` mantienen una referencia directa `id_Estado` a su estado actual.
  - `PEDIDO` y `ENTREGA` registran cada transición válida en `HISTORICO_ESTADO_PEDIDO` y `HISTORICO_ESTADO_ENTREGAS`, cerrando el intervalo anterior (`fecha_Fin`) y abriendo uno nuevo (`fecha_Inicio`). El estado vigente de un pedido o entrega corresponde al registro activo de su tabla histórica (`fecha_Fin IS NULL`), pudiendo exponerse como atributo calculado/desnormalizado en la entidad JPA para optimizar consultas.
- **Unificación de nombres:** Se normaliza el estado final exitoso de parada a **`ENTREGADA`** y el de pedido a **`ENTREGADO`**.

---

## 2. Entidad: PEDIDO (Propietario: `pedidos-service` — Puerto `8081`)

### 2.1. Estados válidos (`ambito = PEDIDO`)

| Estado | Tipo | Descripción |
| :--- | :--- | :--- |
| **`PENDIENTE`** | Inicial / Reprogramable | Pedido registrado con `cant_Intentos_Fallidos = 0` (o devuelto a cola tras intento fallido `< 3`), disponible para planificación. |
| **`EN_RUTA`** | Intermedio | Pedido incluido en una entrega cuyo recorrido ya fue iniciado por el repartidor. |
| **`ENTREGADO`** | Final | Paquete recibido por el destinatario; su parada asociada se resolvió como `ENTREGADA`. |
| **`DEVUELTO`** | Final | Pedido que alcanzó `cant_Intentos_Fallidos == 3` y retorna a logística para devolución. |
| **`CANCELADO`** | Final | Pedido anulado administrativamente por el operador antes de salir a ruta. |

### 2.2. Diagrama de estados (Mermaid)

```mermaid
stateDiagram-v2
    [*] --> PENDIENTE : registrarPedido()
    PENDIENTE --> EN_RUTA : iniciarRuta() [desde Entregas]
    PENDIENTE --> CANCELADO : cancelarPedido()

    EN_RUTA --> ENTREGADO : registrarEntregaExitosa() [RN03]
    EN_RUTA --> PENDIENTE : registrarIntentoFallido() [intentos < 3 / RN01]
    EN_RUTA --> DEVUELTO : registrarIntentoFallido() [intentos == 3 / RN01]

    ENTREGADO --> [*]
    DEVUELTO --> [*]
    CANCELADO --> [*]
```

### 2.3. Tabla de transiciones y reglas de negocio

| Estado origen | Estado destino | Disparador / Endpoint | Reglas de negocio y efectos | Rechazos (HTTP 400 / 409) e Idempotencia |
| :--- | :--- | :--- | :--- | :--- |
| *(Inicio)* | `PENDIENTE` | `POST /pedidos` (`OPERADOR_LOGISTICO`) | Crea el pedido con `cant_Intentos_Fallidos = 0` y `token_Seguimiento` único. Abre registro en `HISTORICO_ESTADO_PEDIDO` (`fecha_Fin = null`). | Datos inválidos (`400`) o `id_Deposito` inexistente/inactivo (`404`/`422`). |
| `PENDIENTE` | `EN_RUTA` | `PATCH /pedidos/{id}/inicio-ruta` (Interno: `entregas-service`) | Se ejecuta al iniciar la entrega que contiene al pedido. Cierra intervalo previo y abre registro `EN_RUTA` en `HISTORICO_ESTADO_PEDIDO`, persiste `idOperacion` (`OP-INICIO-{idEntrega}-{codParada}`). | **Idempotencia:** si `idOperacion` (`OP-INICIO-{idEntrega}-{codParada}`) ya fue procesado para el pedido, devuelve `200 OK` (`reintentoDetectado: true`) sin duplicar historial.<br>**Rechazo:** pedido en otro estado (`ENTREGADO`, `DEVUELTO`, `CANCELADO`) o asignado a otra entrega ante un `idOperacion` nuevo (`409 Conflict`). |
| `EN_RUTA` | `ENTREGADO` | `PATCH /pedidos/{id}/entrega` (Interno: `entregas-service`) | **RN03:** Confirma entrega exitosa. Cierra historial activo, registra `ENTREGADO` y persiste `idOperacion` (`OP-ENTREGA-{idEntrega}-{codParada}`). | **Idempotencia:** si `idOperacion` (`OP-ENTREGA-{idEntrega}-{codParada}`) ya fue procesado para el pedido, devuelve `200 OK` (`reintentoDetectado: true`) sin error.<br>**Rechazo:** pedido en otro estado ante un `idOperacion` nuevo (`409 Conflict`). |
| `EN_RUTA` | `PENDIENTE` | `PATCH /pedidos/{id}/intento-fallido` (Interno: `entregas-service`) | **RN01:** Incrementa de forma idempotente `cant_Intentos_Fallidos` (`+1`) y persiste `idOperacion` (`OP-FALLO-{idEntrega}-{codParada}`). Si el nuevo total es `< 3`, retorna a `PENDIENTE` para futura replanificación. | **Idempotencia:** si `idOperacion` (`OP-FALLO-{idEntrega}-{codParada}`) ya fue procesado, devuelve `200 OK` (`reintentoDetectado: true`) con el estado actual sin volver a incrementar `cant_Intentos_Fallidos`.<br>**Rechazo:** pedido no está en `EN_RUTA` para un `idOperacion` nuevo (`409 Conflict`). |
| `EN_RUTA` | `DEVUELTO` | `PATCH /pedidos/{id}/intento-fallido` (Interno: `entregas-service`) | **RN01:** Incrementa de forma idempotente `cant_Intentos_Fallidos` (`+1`) y persiste `idOperacion` (`OP-FALLO-{idEntrega}-{codParada}`). Al llegar a `3`, pasa a estado final `DEVUELTO`. | **Idempotencia:** si `idOperacion` (`OP-FALLO-{idEntrega}-{codParada}`) ya fue procesado (ej. en el 3.º intento), devuelve `200 OK` (`reintentoDetectado: true`) con `estado = DEVUELTO` y `cantIntentosFallidos = 3`.<br>**Rechazo:** pedido ya está `DEVUELTO`, `CANCELADO` o `ENTREGADO` ante un `idOperacion` nuevo (`409 Conflict`). |
| `PENDIENTE` | `CANCELADO` | `PATCH /pedidos/{id}/cancelacion` (`OPERADOR_LOGISTICO`) | Cancela el pedido si está `PENDIENTE` y no asignado a una entrega activa. Registra en `HISTORICO_ESTADO_PEDIDO`. | Pedido en `EN_RUTA`, `ENTREGADO`, `DEVUELTO` o `CANCELADO` (`409 Conflict`). |

---

## 3. Entidad: ENTREGA (Propietario: `entregas-service` — Puerto `8082`)

### 3.1. Estados válidos (`ambito = ENTREGA`)

| Estado | Tipo | Descripción |
| :--- | :--- | :--- |
| **`PLANIFICADO`** | Inicial | Despacho creado con vehículo asignado, paradas ordenadas por OSRM y clima validado. El vehículo aún no partió del depósito. |
| **`EN_CURSO`** | Intermedio | Recorrido iniciado por el repartidor (`fecha_Inicio` registrada); vehículo `EN_VIAJE` y pedidos `EN_RUTA`. |
| **`FINALIZADO`** | Final | Todas las paradas tienen estado final (`ENTREGADA` o `FALLIDA`), `fecha_Fin` registrada y vehículo liberado. |

### 3.2. Diagrama de estados (Mermaid)

```mermaid
stateDiagram-v2
    [*] --> PLANIFICADO : planificarEntrega() [RN02, RN06, RN07]
    PLANIFICADO --> EN_CURSO : iniciarEntrega()
    EN_CURSO --> FINALIZADO : cerrarEntrega() [RN05]
    FINALIZADO --> [*]
```

### 3.3. Tabla de transiciones y reglas de negocio

| Estado origen | Estado destino | Disparador / Endpoint | Reglas de negocio y efectos | Rechazos (HTTP 400 / 409 / 422) |
| :--- | :--- | :--- | :--- | :--- |
| *(Inicio)* | `PLANIFICADO` | `POST /entregas` (`OPERADOR_LOGISTICO`) | **RN02, RN06, RN07:** Valida vehículo `DISPONIBLE`, pedidos `PENDIENTE` del mismo depósito y sin otra entrega activa, peso/volumen `<=` capacidad del vehículo, geocodificación (Nominatim), ruta (OSRM) y clima apto (Open-Meteo). Crea paradas en `PENDIENTE` (`id_Direccion` de destino) y abre `HISTORICO_ESTADO_ENTREGAS` (`fecha_Fin = null`). | Capacidad excedida, depósitos distintos, vehículo no disponible, clima adverso o error de geocodificación. |
| `PLANIFICADO` | `EN_CURSO` | `PATCH /entregas/{id}/inicio` (`REPARTIDOR`) | Genera `idOperacion = OP-INICIO-{idEntrega}-{codParada}` por parada, notifica a `pedidos-service` (`PATCH /pedidos/{id}/inicio-ruta`) y, cuando todos responden `200 OK`, pasa entrega a `EN_CURSO` (`fecha_Inicio`) y vehículo a `EN_VIAJE`. | Entrega no está en `PLANIFICADO` (`409`) o falla llamada a `pedidos-service` (`503`). |
| `EN_CURSO` | `FINALIZADO` | `PATCH /entregas/{id}/cierre` (`OPERADOR_LOGISTICO` / `REPARTIDOR`) | **RN05:** Verifica que **0 paradas** estén `PENDIENTE`. Registra `fecha_Fin`, pasa entrega a `FINALIZADO` y libera vehículo a `DISPONIBLE` (o `EN_MANTENIMIENTO` si se reporta avería). | Existen paradas `PENDIENTE` o la entrega no está `EN_CURSO` (`409`). |

---

## 4. Entidad: PARADA (Propietario: `entregas-service` — Puerto `8082`)

### 4.1. Estados válidos (`ambito = PARADA`)

| Estado | Tipo | Descripción |
| :--- | :--- | :--- |
| **`PENDIENTE`** | Inicial | Parada creada al planificar la entrega, pendiente de resolución en campo. |
| **`ENTREGADA`** | Final | Entrega concretada exitosamente en el domicilio de destino. |
| **`FALLIDA`** | Final | Intento de entrega no concretado (requiere motivo obligatorio). |

### 4.2. Diagrama de estados (Mermaid)

```mermaid
stateDiagram-v2
    [*] --> PENDIENTE : crearParadaAlPlanificar()
    PENDIENTE --> ENTREGADA : registrarEntrega() [RN03]
    PENDIENTE --> FALLIDA : registrarFallo() [RN01, RN04]
    ENTREGADA --> [*]
    FALLIDA --> [*]
```

### 4.3. Tabla de transiciones y reglas de negocio

| Estado origen | Estado destino | Disparador / Endpoint | Reglas de negocio y efectos | Rechazos (HTTP 400 / 409) |
| :--- | :--- | :--- | :--- | :--- |
| *(Inicio)* | `PENDIENTE` | Interno en `POST /entregas` | Crea una fila en `PARADA` por cada pedido con `nro_Pedido`, `id_Direccion` de destino y su `orden` de visita calculado por OSRM. | — |
| `PENDIENTE` | `ENTREGADA` | `PATCH /paradas/{id}/entrega` (`REPARTIDOR`) | **RN03:** Valida entrega padre `EN_CURSO` y parada `PENDIENTE`. Genera `idOperacion = OP-ENTREGA-{idEntrega}-{codParada}`, invoca `PATCH /pedidos/{id}/entrega` en `pedidos-service` y actualiza parada a `ENTREGADA`. | Parada ya resuelta (`409`) o entrega no está `EN_CURSO` (`409`). |
| `PENDIENTE` | `FALLIDA` | `PATCH /paradas/{id}/fallo` (`REPARTIDOR`) | **RN01, RN04:** Exige `motivo` obligatorio. Valida entrega `EN_CURSO` y parada `PENDIENTE`. Genera `idOperacion = OP-FALLO-{idEntrega}-{codParada}`, invoca idempotentemente `PATCH /pedidos/{id}/intento-fallido` y actualiza parada a `FALLIDA`. | Falta `motivo` (`400`), parada ya resuelta (`409`) o entrega no está `EN_CURSO` (`409`). |

---

## 5. Entidad: VEHÍCULO (Propietario: `entregas-service` — Puerto `8082`)

### 5.1. Estados válidos (`ambito = VEHICULO`)

| Estado | Tipo | Descripción |
| :--- | :--- | :--- |
| **`DISPONIBLE`** | Operativo | Vehículo activo en depósito y apto para ser asignado a una entrega. |
| **`EN_VIAJE`** | Operativo | Vehículo ejecutando una entrega en estado `EN_CURSO`. |
| **`EN_MANTENIMIENTO`** | No operativo | Vehículo fuera de servicio por mantenimiento o falla mecánica. |
| **`DE_BAJA`** | Final | Vehículo retirado definitivamente de la flota. |

### 5.2. Diagrama de estados (Mermaid)

```mermaid
stateDiagram-v2
    [*] --> DISPONIBLE : registrarVehiculo()
    DISPONIBLE --> EN_VIAJE : iniciarEntrega()
    EN_VIAJE --> DISPONIBLE : cerrarEntrega() [apto / RN05]
    EN_VIAJE --> EN_MANTENIMIENTO : cerrarEntrega() [con avería / RN05]
    DISPONIBLE --> EN_MANTENIMIENTO : cambiarDisponibilidad(MANTENIMIENTO)
    EN_MANTENIMIENTO --> DISPONIBLE : cambiarDisponibilidad(DISPONIBLE)
    DISPONIBLE --> DE_BAJA : darDeBajaVehiculo()
    EN_MANTENIMIENTO --> DE_BAJA : darDeBajaVehiculo()
    DE_BAJA --> [*]
```

### 5.3. Tabla de transiciones y reglas de negocio

| Estado origen | Estado destino | Disparador / Endpoint | Reglas de negocio y efectos | Rechazos (HTTP 409) |
| :--- | :--- | :--- | :--- | :--- |
| *(Inicio)* | `DISPONIBLE` | `POST /vehiculos` (`OPERADOR_LOGISTICO`) | Alta con `cod_Matricula` único, `id_Deposito`, `capacidad_Peso` y `capacidad_Volumen`. | Matrícula duplicada o depósito inválido. |
| `DISPONIBLE` | `EN_VIAJE` | Interno en `PATCH /entregas/{id}/inicio` | El vehículo inicia el recorrido planificado. *(Mientras la entrega está `PLANIFICADO`, el vehículo no puede asignarse a otra entrega activa).* | Vehículo no está `DISPONIBLE` o tiene entrega activa. |
| `EN_VIAJE` | `DISPONIBLE` / `EN_MANTENIMIENTO` | Interno en `PATCH /entregas/{id}/cierre` | **RN05:** Libera el vehículo a `DISPONIBLE`, o a `EN_MANTENIMIENTO` si se reporta falla mecánica al cierre. | Entrega aún tiene paradas `PENDIENTE`. |
| `DISPONIBLE` ↔ `EN_MANTENIMIENTO` | Alterno | `PATCH /vehiculos/{matricula}/disponibilidad` (`OPERADOR_LOGISTICO`) | Cambia estado operativo entre libre y mantenimiento. | Vehículo `EN_VIAJE`, asignado a entrega `PLANIFICADO` o `DE_BAJA`. |
| `DISPONIBLE` o `EN_MANTENIMIENTO` | `DE_BAJA` | `PATCH /vehiculos/{matricula}/baja` (`OPERADOR_LOGISTICO`) | Retiro definitivo de flota. | Vehículo `EN_VIAJE` o comprometido en entrega `PLANIFICADO`. |