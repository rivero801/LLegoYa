# Estados y transiciones — LlegoYa

Las máquinas reflejan los estados persistidos y las transiciones ejecutadas por los controladores y servicios actuales. Los estados pertenecen a catálogos **estado** separados por esquema. Pedido y Entrega leen el estado vigente de su tabla histórica; Parada y Vehículo guardan **id_estado** directamente.

## Pedido · pedidos-service :8081

El catálogo de ámbito **PEDIDO** contiene **PENDIENTE**, **EN_RUTA**, **ENTREGADO**, **DEVUELTO** y **CANCELADO**. No hay un enum EstadoPedido en **llegoya-commons**.

~~~mermaid
stateDiagram-v2
    [*] --> PENDIENTE : POST /pedidos
    PENDIENTE --> EN_RUTA : PATCH interno /inicio-ruta
    PENDIENTE --> CANCELADO : PATCH /cancelacion
    EN_RUTA --> ENTREGADO : PATCH interno /entrega
    EN_RUTA --> PENDIENTE : PATCH interno /intento-fallido, intento 1 o 2
    EN_RUTA --> DEVUELTO : PATCH interno /intento-fallido, intento 3
    ENTREGADO --> [*]
    DEVUELTO --> [*]
    CANCELADO --> [*]
~~~

| Origen | Destino | Ruta y condición efectiva |
|---|---|---|
| Nuevo | **PENDIENTE** | **POST /pedidos**, Operador Logístico. Valida el depósito activo en Entregas, crea la dirección, el token aleatorio y el primer historial. |
| **PENDIENTE** | **EN_RUTA** | **PATCH /pedidos/{id}/inicio-ruta**, solo identidad técnica **INTERNAL_SERVICE**. Requiere pedido, entrega y parada válidos. La misma orden para la misma entrega/parada es idempotente. |
| **EN_RUTA** | **ENTREGADO** | **PATCH /pedidos/{id}/entrega**, solo **INTERNAL_SERVICE**. Requiere la entrega asociada, la parada y la orden de inicio ya registrada. Guarda **fechaEntrega** en el historial. |
| **EN_RUTA** | **PENDIENTE** | **PATCH /pedidos/{id}/intento-fallido**, solo **INTERNAL_SERVICE**. Incrementa el contador, cierra y abre historial, limpia **id_entrega_actual**. Ocurre en los fallos 1 y 2. |
| **EN_RUTA** | **DEVUELTO** | El mismo PATCH al tercer fallo. El contador queda en 3 y el pedido es terminal. |
| **PENDIENTE** | **CANCELADO** | **PATCH /pedidos/{id}/cancelacion**, Operador Logístico. No requiere cuerpo. |
| Sin cambio | Sin cambio | **PUT /pedidos/{id}** solo edita un pedido **PENDIENTE**; no agrega historial. |

El contador representa intentos fallidos confirmados. Una repetición idéntica de una parada ya procesada devuelve el estado y contador vigentes sin volver a incrementarlos. Una operación diferente con la misma parada o clave incompatible responde conflicto.

La comprobación de modificación y cancelación de Pedidos solo verifica que el estado sea **PENDIENTE**; no consulta las reservas de Entregas. Por eso un pedido que ya está reservado por una entrega **PLANIFICADO** todavía puede ser modificado o cancelado. Este es el comportamiento implementado.

**GET /seguimiento/{token}** es público y devuelve número, estado actual y fecha de creación. No agrega una transición.

## Entrega · entregas-service :8082

El catálogo de ámbito **ENTREGA** contiene **PLANIFICADO**, **EN_CURSO** y **FINALIZADO**. El estado actual se obtiene de **historico_estado_entregas**.

~~~mermaid
stateDiagram-v2
    [*] --> PLANIFICADO : POST /entregas
    PLANIFICADO --> EN_CURSO : PATCH /entregas/{id}/inicio
    EN_CURSO --> FINALIZADO : PATCH /entregas/{id}/cierre
    FINALIZADO --> [*]
~~~

| Origen | Destino | Ruta y condición efectiva |
|---|---|---|
| Nueva | **PLANIFICADO** | **POST /entregas**, Operador Logístico. Requiere depósito activo, vehículo disponible del mismo depósito, pedidos **PENDIENTE** del depósito, sin parada en entrega activa y capacidades suficientes. Calcula ruta y verifica clima antes de persistir entrega y paradas. |
| **PLANIFICADO** | **EN_CURSO** | **PATCH /entregas/{id}/inicio**, Repartidor. Notifica el inicio de cada pedido a Pedidos; solo después de todas las respuestas exitosas cambia historial, fecha de inicio y vehículo. |
| **EN_CURSO** | **FINALIZADO** | **PATCH /entregas/{id}/cierre**, Operador Logístico o Repartidor. Requiere vehículo **EN_VIAJE**, al menos una parada y todas las paradas en estado final. **requiereMantenimiento=true** libera el vehículo como **EN_MANTENIMIENTO**; false o cuerpo omitido lo deja **DISPONIBLE**. |

No existe endpoint para cancelar una entrega. Una entrega planificada conserva su vehículo y sus pedidos reservados hasta resolverse por el flujo disponible.

## Parada · entregas-service :8082

El catálogo **PARADA** contiene **PENDIENTE**, **ENTREGADA** y **FALLIDA**. Cada fila es un intento independiente; los reintentos de un mismo pedido generan nuevas filas.

~~~mermaid
stateDiagram-v2
    [*] --> PENDIENTE : crear al planificar
    PENDIENTE --> ENTREGADA : PATCH /paradas/{id}/entrega
    PENDIENTE --> FALLIDA : PATCH /paradas/{id}/fallo
    ENTREGADA --> [*]
    FALLIDA --> [*]
~~~

| Origen | Destino | Ruta y condición efectiva |
|---|---|---|
| Nueva | **PENDIENTE** | Se crea con **POST /entregas**, una por pedido, con orden OSRM y referencias lógicas al pedido y a su dirección destino. |
| **PENDIENTE** | **ENTREGADA** | **PATCH /paradas/{id}/entrega**, Repartidor u Operador Logístico. Solo si la entrega está **EN_CURSO**; primero confirma en Pedidos y luego cambia la parada. |
| **PENDIENTE** | **FALLIDA** | **PATCH /paradas/{id}/fallo**, Repartidor u Operador Logístico. Solo si la entrega está **EN_CURSO**; motivo obligatorio, normalizado con trim, entre 1 y 1000 caracteres. Persiste motivo y fecha de intención antes de invocar Pedidos. La parada cambia después del **2xx** remoto. |

Un fallo remoto deja la parada **PENDIENTE** con la intención original para reintentar el mismo comando. Una parada final no admite otro desenlace.

En la entrega exitosa, la fecha se genera al procesar el endpoint y no se persiste antes de la llamada remota. Si Pedidos confirma y se pierde la respuesta antes del commit local, un nuevo request puede enviar otra fecha con la misma clave y recibir conflicto por payload distinto; no hay recuperación automática de ese caso.

## Vehículo · entregas-service :8082

El catálogo **VEHICULO** contiene **DISPONIBLE**, **EN_VIAJE**, **EN_MANTENIMIENTO** y **DE_BAJA**.

~~~mermaid
stateDiagram-v2
    [*] --> DISPONIBLE : POST /vehiculos
    DISPONIBLE --> EN_VIAJE : inicio de entrega
    EN_VIAJE --> DISPONIBLE : cierre sin mantenimiento
    EN_VIAJE --> EN_MANTENIMIENTO : cierre requiere mantenimiento
    DISPONIBLE --> EN_MANTENIMIENTO : PATCH /disponibilidad
    EN_MANTENIMIENTO --> DISPONIBLE : PATCH /disponibilidad
    DISPONIBLE --> DE_BAJA : PATCH /baja
    EN_MANTENIMIENTO --> DE_BAJA : PATCH /baja
    DE_BAJA --> [*]
~~~

El alta crea el vehículo como **DISPONIBLE**. La disponibilidad solo se cambia entre **DISPONIBLE** y **EN_MANTENIMIENTO**; no cambia mientras el vehículo está en viaje, comprometido con una entrega planificada o dado de baja. La baja definitiva se permite desde disponible o mantenimiento y no tiene retorno.

## Secuencia integral

Las llamadas a las rutas internas de Pedidos salen directamente de Entregas; no atraviesan el Gateway. Las solicitudes de los actores pasan por el Gateway según sus rutas configuradas.

~~~mermaid
sequenceDiagram
    actor O as Operador Logístico
    actor R as Repartidor
    actor C as Cliente/Destinatario
    participant G as api-gateway
    participant P as pedidos-service
    participant E as entregas-service
    participant N as Nominatim opcional
    participant S as OSRM
    participant M as Open-Meteo

    O->>G: POST /pedidos
    G->>P: HTTP + JWT
    P->>E: GET /depositos/{idDeposito}, JWT técnico
    E-->>P: Depósito activo
    P-->>O: 201 + pedido PENDIENTE + token

    O->>G: POST /entregas {idDeposito, codMatricula, pedidosIds}
    G->>E: HTTP + JWT
    E->>P: GET /pedidos?ids=..., JWT técnico
    P-->>E: Pedidos, direcciones y coordenadas
    opt Hay una dirección sin coordenadas y Nominatim está habilitado
        E->>N: Geocodificar dirección
        N-->>E: Latitud y longitud
    end
    E->>S: Calcular recorrido y orden de paradas
    S-->>E: Ruta y métricas
    E->>M: Consultar pronóstico de depósito y destinos
    M-->>E: Condiciones horarias
    E-->>O: 201 + entrega PLANIFICADO + paradas PENDIENTE

    R->>G: PATCH /entregas/{id}/inicio
    G->>E: HTTP + JWT
    loop Cada parada
        E->>P: PATCH /pedidos/{id}/inicio-ruta, JWT técnico + clave
        P-->>E: Pedido EN_RUTA
    end
    E-->>R: 200 + entrega EN_CURSO + vehículo EN_VIAJE

    R->>G: PATCH /paradas/{id}/entrega o /fallo
    G->>E: HTTP + JWT
    E->>P: PATCH interno de entrega o intento fallido
    P-->>E: Pedido actualizado
    E-->>R: 200 + parada ENTREGADA o FALLIDA

    R->>G: PATCH /entregas/{id}/cierre
    G->>E: HTTP + JWT
    E-->>R: 200 + entrega FINALIZADO + vehículo liberado

    C->>G: GET /seguimiento/{token}
    G->>P: Ruta pública
    P-->>C: Número, estado y fecha de creación
~~~

Para claves, cuerpos internos e idempotencia, ver [Contratos internos](CONTRATOS_INTERNOS.md) y [Idempotencia y recuperación](IDEMPOTENCIA_Y_RECUPERACION.md).
