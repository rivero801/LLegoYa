# T06 — Idempotencia y recuperación

## Objetivo y alcance

Entregas coordina operaciones que modifican también Pedidos. Una respuesta HTTP puede perderse después de que Pedidos confirme su transacción. Un recorrido puede quedar iniciado en algunos pedidos y pendiente en otros. T06 define cómo reconocer cada comando, reanudarlo tras una caída y comprobar que los estados convergen sin duplicar efectos.

El diseño propone coordinación por HTTP con registros persistidos en PostgreSQL y transacciones locales. Entregas guarda la intención antes de enviarla. Pedidos guarda el efecto aplicado antes de responder. Cada servicio administra su propio esquema. La implementación, las migraciones y los cambios de contrato pertenecen a las tareas indicadas más abajo.

El diseño se apoya en el [DER de T03](DER.md), los [contratos internos de T04](CONTRATOS_INTERNOS.md), el documento de [estados y transiciones](ESTADOS_Y_TRANSICIONES.md), la [matriz de seguridad](MATRIZ_Y_SEGURIDAD.md) y la [separación de esquemas de T08](../infra/postgres/README.md).

## Reglas e invariantes

| Invariante | Aplicación |
|---|---|
| Un reenvío HTTP conserva el intento original | La parada conserva su `codParada` y el comando mantiene la identidad y el contenido. Una reprogramación real crea otra parada y conserva la anterior en el historial. |
| El tercer fallo confirmado lleva el pedido a `DEVUELTO` | Ante un fallo nuevo y válido, Pedidos aumenta `cantIntentosFallidos`. Con menos de tres, el pedido vuelve a `PENDIENTE`. Los duplicados mantienen el contador. |
| Cada parada admite un único desenlace | La resolución final es `ENTREGADA` o `FALLIDA`. Entregas solo confirma el cambio tras recibir `200` de Pedidos. El diseño protege también esta exclusión en Pedidos. |
| El efecto de un comando se confirma en una sola transacción local | Pedidos confirma estado, contador cuando corresponda, historial y registro del comando juntos. Entregas confirma el estado local junto con el registro de la confirmación remota. |
| El recorrido se activa tras confirmar todos sus pedidos | Hasta entonces la entrega sigue `PLANIFICADO` y el vehículo `DISPONIBLE`, con sus reservas activas. Tras la última confirmación, Entregas actualiza entrega, vehículo e historial. |
| Un inicio parcial conserva sus reservas | Una respuesta perdida o un conflicto posterior requiere reconciliación. Mientras el inicio siga parcial, las reservas permanecen activas aunque venza el presupuesto de reintentos. |
| Cada servicio accede a su propio esquema | Los identificadores ajenos son referencias lógicas. Entregas coordina con Pedidos por HTTP y cada servicio aplica sus propias migraciones. |

La confirmación remota precede al cambio local. En ese intervalo, las lecturas pueden mostrar estados distintos entre servicios. La recuperación aplica los pasos que quedan pendientes. Una entrega solo puede cerrarse cuando todas sus paradas tienen un resultado final, según RN05.

## Identidad y respuesta a duplicados

La identidad lógica es `(codParada, tipo de comando)` dentro del contrato Entregas → Pedidos. `codParada` identifica un intento y el tipo separa inicio, éxito y fallo. Se conserva el mismo `X-Idempotency-Key` en todos los envíos de ese comando. Un UUID adicional es innecesario mientras Entregas sea el único emisor y `codParada` sea único en su dominio.

| Comando interno | Valor de `X-Idempotency-Key` | Origen |
|---|---|---|
| `PATCH /pedidos/{id}/intento-fallido` | `parada-{codParada}-fallo` | Definido por T04 |
| `PATCH /pedidos/{id}/inicio-ruta` | `parada-{codParada}-inicio-ruta` | Propuesta de T06 |
| `PATCH /pedidos/{id}/entrega` | `parada-{codParada}-entrega` | Propuesta de T06 |

Los PATCH llevan `Authorization` con token de servicio, `X-Correlation-Id` y `X-Idempotency-Key`. T12 valida la identidad del emisor y el permiso `INTERNAL_SERVICE`. El ID de correlación sirve para buscar la operación en ambos servicios. La clave de idempotencia identifica el efecto de negocio y se conserva aunque cambie el token o la correlación de una nueva solicitud.

Pedidos compara el identificador del pedido en la URL, el tipo, `idEntrega`, `codParada` y los campos aplicables del DTO. La comparación usa valores deserializados, incluido el instante UTC cuando corresponda. El orden de propiedades JSON, el token y las cabeceras de trazabilidad quedan fuera del contenido comparado. Entregas conserva el motivo y la fecha originales al reenviar.

| Solicitud | Decisión |
|---|---|
| Primer comando válido para el pedido y su intento | Aplicar su transición y registrar el resultado antes de responder. |
| Misma clave con el mismo contenido, ya aplicado | Reconocer el efecto sin volver a escribir historial ni contador. En el fallo, T04 exige devolver `200` con el estado y contador vigentes, incluso si el pedido cambió después. Entregas confirma su parada a partir de la respuesta al comando, aunque el estado vigente de Pedidos corresponda a un intento posterior. |
| Misma clave con contenido diferente | Devolver `409 Conflict` y conservar el comando original. Para T32, Entregas persiste motivo normalizado y fecha UTC antes del envío; un reintento debe reenviar ambos valores sin regenerarlos. |
| Éxito y fallo compiten por la misma parada | Solo una resolución puede confirmarse. La otra se rechaza con el conflicto acordado, incluso si llega con una clave distinta. |
| Reenvío de inicio cuando el pedido ya salió de `EN_RUTA`, o confirmación de éxito desde otra parada sobre un pedido ya `ENTREGADO` | Requiere acuerdo con Pedidos. T04 contempla `200` para el inicio repetido en la misma entrega mientras sigue `EN_RUTA` y para un pedido ya entregado. La asociación histórica evita confirmar por accidente otro intento. |

## Persistencia propuesta

Los nombres son conceptuales. Cada tabla y sus restricciones se implementarán en la tarea propietaria.

| Esquema y registro | Atributos mínimos | Responsabilidad y restricciones |
|---|---|---|
| `pedidos.comando_aplicado` | `tipo`, `codParada`, `nroPedido`, `idEntrega`, clave, contenido comparable, resultado y fecha de aplicación | Unicidad de `(codParada, tipo)`. Unicidad adicional de `codParada` para resultados finales de éxito o fallo. La relación con Pedido es local. Entrega y parada son referencias lógicas. |
| `entregas.parada` (T32) | `motivo_intento_fallo`, `fecha_intento_fallo`, `motivo_fallo`, `fecha_resolucion` | V6 persiste el payload original aunque Pedidos no responda. Solo tras un `2xx` se copia el motivo a `motivo_fallo` y se establece el resultado `FALLIDA`; la fecha original se conserva para idempotencia y auditoría. |
| `entregas.inicio_recorrido` | `idEntrega`, estado del inicio, fecha de creación y fecha de confirmación | Un solo inicio por entrega. Fija el conjunto de paradas a partir de los comandos de inicio creados en la misma transacción. La entrega se activa al confirmar todos. |
| `entregas.comando_pendiente` | `idEntrega`, `codParada`, `nroPedido`, tipo, clave, payload original, correlación, fase, envíos usados, próxima ejecución, vencimiento del reclamo, versión del reclamo y último resultado | Unicidad por parada y tipo. Una sola intención de desenlace por parada. Las fases distinguen pendiente, en envío, confirmado y en revisión. El reclamo con vencimiento permite retomar trabajo tras un reinicio. |
| `entregas.reserva_pedido_activa` | `nroPedido`, `idEntrega` | Un solo poseedor activo por pedido, con `nroPedido` único. El historial se conserva en las paradas aunque se libere la reserva. |
| `entregas.reserva_vehiculo_activa` | `codMatricula`, `idEntrega` | Una reserva activa por matrícula canónica, incluso mientras el vehículo figure `DISPONIBLE` y la entrega siga `PLANIFICADO`. PostgreSQL impide dos vehículos cuya matrícula sólo difiera en mayúsculas o espacios extremos. |

**Límites transaccionales.** En Pedidos, bloquear la fila del pedido, consultar el registro de comandos y comprobar la asociación con el inicio de esa parada antes de aplicar una transición nueva. El registro de inicio permite identificar el intento vigente. Estado, historial, contador y registro se confirman juntos. En Entregas, una transacción crea la intención y otra registra la confirmación y el efecto local. Durante el inicio, se puede registrar cada confirmación por separado. La comprobación de que se recibieron todas y la activación se hacen bajo el mismo bloqueo local.

La llamada HTTP se hace con la transacción cerrada. Entregas registra el reclamo y contabiliza el intento antes de enviar. Si cae entre el reclamo y el envío, ese intento cuenta de forma conservadora. Si el reclamo vence, el proceso programado recupera el trabajo con la misma clave. La versión del reclamo impide que una respuesta tardía sobrescriba un resultado más reciente. Pedidos vuelve a proteger el efecto si excepcionalmente se solapan dos envíos.

T13 y T14 deben mantener un solo intervalo de historial vigente por agregado. Puede protegerse con un índice único parcial sobre las filas cuya fecha de fin sea nula. [Índices parciales de PostgreSQL](https://www.postgresql.org/docs/17/indexes-partial.html)

## Secuencias

### 1. Inicio normal

Entregas valida la entrega planificada y el vehículo reservado, registra el inicio y los comandos en una transacción local. La transición a `EN_CURSO` ocurre después de la última confirmación.

```mermaid
sequenceDiagram
    actor R as Repartidor
    participant E as Entregas
    participant P as Pedidos
    R->>E: PATCH de inicio
    E->>E: Guardar inicio y comandos por parada
    loop Cada parada de la entrega
        E->>P: PATCH inicio-ruta con clave de la parada
        P->>P: Confirmar EN_RUTA, historial y comando
        P-->>E: HTTP 200
        E->>E: Registrar confirmación de la parada
    end
    E->>E: Confirmar EN_CURSO, EN_VIAJE e historial
    E-->>R: Inicio confirmado
```

### 2. Inicio parcialmente confirmado

La entrega y el vehículo conservan sus estados previos y sus reservas. El nuevo envío se dirige al comando pendiente. Si el último envío alcanzó a Pedidos, su registro determina si corresponde reconocerlo.

```mermaid
sequenceDiagram
    participant E as Entregas
    participant P as Pedidos
    E->>P: Iniciar pedido A
    P-->>E: HTTP 200
    E->>E: Registrar confirmación de A
    E->>P: Iniciar pedido B
    Note over E,P: La respuesta de B vence o se pierde
    Note over E: PLANIFICADO y DISPONIBLE con reservas activas
    E->>P: Reenviar inicio de B con la misma clave
    P-->>E: HTTP 200 tras aplicar o reconocer el comando
    E->>E: Confirmar todos los pedidos y activar recorrido
```

### 3. Confirmación exitosa

Entregas registra la intención mientras la parada sigue `PENDIENTE`. Solo después del `200` confirma el desenlace local.

```mermaid
sequenceDiagram
    actor R as Repartidor
    participant E as Entregas
    participant P as Pedidos
    R->>E: PATCH de entrega de parada
    E->>E: Guardar intención de éxito
    E->>P: PATCH entrega con clave y fecha originales
    P->>P: Confirmar ENTREGADO, historial y comando
    P-->>E: HTTP 200
    E->>E: Confirmar parada ENTREGADA y comando
    E-->>R: Resolución confirmada
```

### 4. Registro de intento fallido

Con menos de tres fallos confirmados, Pedidos deja el pedido `PENDIENTE` para futura reprogramación. Antes de llamar a Pedidos, Entregas confirma en una transacción breve el motivo normalizado y la fecha original; la llamada HTTP ocurre con esa transacción cerrada. Tras un `2xx`, una segunda transacción marca la parada `FALLIDA`. Si Pedidos falla o vence el timeout, la parada sigue `PENDIENTE` y el reintento reutiliza motivo y fecha.

```mermaid
sequenceDiagram
    actor R as Repartidor
    participant E as Entregas
    participant P as Pedidos
    R->>E: PATCH de fallo con motivo
    E->>E: Persistir motivo y fecha originales; cerrar transacción
    E->>P: PATCH intento-fallido con clave de la parada
    P->>P: Confirmar incremento a uno o dos e historial PENDIENTE
    P-->>E: HTTP 200 con estado y contador
    E->>E: Confirmar parada FALLIDA en una transacción local
    E-->>R: Fallo registrado
```

### 5. Pérdida de respuesta después del commit remoto

Un timeout deja el resultado incierto. Al repetir el comando, Pedidos reconoce su registro aplicado. El caso muestra un fallo y se aplica el mismo principio a una confirmación exitosa.

```mermaid
sequenceDiagram
    participant E as Entregas
    participant P as Pedidos
    E->>P: Enviar fallo
    P->>P: Confirmar fallo y registro en PostgreSQL
    P--xE: Se pierde el HTTP 200
    Note over E: La parada sigue PENDIENTE
    E->>P: Reenviar la misma clave y el mismo contenido
    P->>P: Reconocer registro y leer resultado vigente
    P-->>E: HTTP 200 sin repetir el efecto
    E->>E: Confirmar parada FALLIDA
```

### 6. Caída y recuperación de Pedidos

Tras agotar el bloque contractual, Entregas conserva el comando. El tramo diferido del diagrama es la propuesta de T06 y requiere aprobación.

```mermaid
sequenceDiagram
    actor R as Repartidor
    participant E as Entregas
    participant P as Pedidos
    R->>E: Resolver parada
    E->>E: Guardar comando
    loop Envío inicial y hasta dos reintentos inmediatos
        E->>P: Enviar mismo comando
        Note over E,P: Pedidos no responde
    end
    E-->>R: HTTP 503 si la solicitud sigue activa
    Note over E: Parada PENDIENTE y comando conservado
    Note over P: Pedidos vuelve a estar disponible
    E->>P: Reanudar en la ventana diferida propuesta
    P-->>E: HTTP 200
    E->>E: Confirmar el desenlace pendiente
```

### 7. Duplicados concurrentes

El bloqueo local serializa la lectura del registro y la escritura del efecto. Si ambos envíos son equivalentes, uno aplica y el otro reconoce. Si divergen, el segundo recibe el conflicto acordado.

```mermaid
sequenceDiagram
    participant A as Envío A
    participant B as Envío B
    participant P as Pedidos
    A->>P: Mismo comando
    B->>P: Mismo comando
    P->>P: A bloquea el pedido y confirma un único efecto
    P-->>A: HTTP 200 aplicado
    P->>P: B obtiene el bloqueo y lee el registro
    P-->>B: HTTP 200 reconocido
```

### 8. Reinicio de Entregas

El proceso programado recupera comandos pendientes o con un reclamo vencido. El reenvío mantiene el payload y respeta el presupuesto persistido, tanto si el envío anterior llegó como si quedó sin salir.

```mermaid
sequenceDiagram
    participant E as Entregas
    participant D as Base de Entregas
    participant P as Pedidos
    E->>D: Confirmar comando y reclamo de envío
    E->>P: Enviar comando
    Note over E: Reinicio antes de registrar confirmación
    E->>D: Recuperar comando al vencer el reclamo
    D-->>E: Payload, clave y presupuesto persistidos
    E->>P: Reenviar el mismo comando
    P-->>E: HTTP 200 aplicado o reconocido
    E->>D: Confirmar efecto local y finalizar comando
```

### 9. Tercer intento fallido

La nueva parada identifica el tercer fallo real. Repetir el comando de esa parada conserva el contador en tres y mantiene disponibles las tres paradas históricas.

```mermaid
sequenceDiagram
    participant E as Entregas
    participant P as Pedidos
    Note over P: Pedido EN_RUTA con dos fallos confirmados
    E->>P: Registrar fallo de la tercera parada
    P->>P: Confirmar contador 3, DEVUELTO, historial y comando
    P-->>E: HTTP 200 con DEVUELTO y contador 3
    E->>E: Confirmar tercera parada FALLIDA
    E->>P: Duplicado de la tercera parada
    P-->>E: HTTP 200 con DEVUELTO y contador 3
```

## Política de reintentos y revisión

El contador de envíos HTTP es técnico y vive en Entregas. `cantIntentosFallidos` pertenece a Pedidos y solo aumenta por un fallo de entrega confirmado de una parada nueva.

| Situación | Acción |
|---|---|
| Timeout, desconexión, respuesta perdida o `502`, `503` o `504` transitorio | Tratar el efecto como incierto. Repetir el PATCH conservando la clave y el contenido. Si responde Pedidos con un comando ya aplicado, reconocer su resultado. |
| Bloque inmediato para resolver una parada | T04 establece un envío inicial y hasta dos reintentos, a 300 y 600 ms. Si se agota, la parada sigue `PENDIENTE` y Entregas devuelve `503 SERVICIO_REMOTO_NO_DISPONIBLE` si aún controla la respuesta. |
| Recuperación diferida para resolver una parada | Propuesta pendiente de acuerdo para T35. Programar hasta tres envíos adicionales, con un máximo de **seis envíos totales** por comando. Persistir el próximo envío y los intentos usados. Los plazos diferidos quedan por definir. |
| Inicio distribuido | Reanudar los comandos pendientes, agrupados por entrega. El presupuesto y los intervalos de inicio requieren acuerdo propio. T04 define los dos reintentos inmediatos para la resolución de paradas. |
| `400`, `401`, `403`, `404`, `422` o `500` sin evidencia de transitoriedad | Detener el reenvío automático y registrar el diagnóstico. Corregir el problema de datos, credenciales, contrato o servicio antes de reanudar. |
| `409` por transición, identidad o desenlace incompatible | Detener el reenvío. Revisar la operación aplicada, la asociación con la parada y los comandos ya confirmados antes de decidir cómo continuar. |
| Presupuesto agotado o discrepancia sin resolver | Mantener la operación en revisión junto con sus reservas cuando corresponda. Comparar los registros de ambos servicios por clave, pedido, entrega y parada. Reanudar solo con decisión explícita, conservando identidad y payload. |
| Timeout en `POST /entregas` | Consultar el estado antes de repetir la mutación. T04 no define una clave pública para reproducir el `201`. La exclusión de reservas protege la asignación activa, pero no reconstruye esa respuesta. |

T04 fija 2 s de conexión y 5 s de lectura para la consulta a Pedidos durante la planificación. Estos valores son distintos del presupuesto acumulado de los PATCH. El equipo debe alinear ese presupuesto con el timeout del Gateway de T10. Un `504` del Gateway solo indica que terminó su espera. Entregas puede seguir procesando el comando persistido y el consumidor puede consultar el estado por las rutas previstas.

La recuperación prioriza completar los pasos pendientes. Si una transición remota ya fue aplicada y un conflicto definitivo bloquea el resto, T04 carece de una operación inversa acordada. La revisión manual debe dejar evidencia del estado de ambos servicios antes de cualquier corrección o liberación.

## Concurrencia y reservas

Pedidos bloquea la fila del agregado durante la aplicación del comando. La unicidad del registro complementa ese bloqueo. La exclusión entre éxito y fallo se protege también por parada. Entregas bloquea localmente la parada para resolverla y la entrega para iniciar o cerrar. Si dos caminos necesitan tomar varios bloqueos, deben seguir el mismo orden dentro del servicio. [Bloqueos de filas en PostgreSQL](https://www.postgresql.org/docs/17/explicit-locking.html)

Tras consultar los proveedores, la planificación bloquea la fila del vehículo y revalida su estado, depósito y capacidad. En la misma transacción registra la entrega, sus paradas, su historial y las reservas, primero la matrícula y luego los pedidos por número ascendente. Cada inserción identifica su restricción con `ON CONFLICT ON CONSTRAINT`. Una colisión revierte la planificación entera y, después del rollback, devuelve el `409` contractual con `PEDIDO_YA_COMPROMETIDO` o `VEHICULO_NO_DISPONIBLE`. El cierre libera las reservas y confirma la entrega, el historial y el vehículo en una sola transacción.

La migración V7 carga las reservas de las entregas con historial vigente `PLANIFICADO` o `EN_CURSO`, con el mismo criterio que la consulta de pedidos comprometidos de T28. Antes crea la unicidad canónica de `matricula_canonica(cod_matricula)` y rechaza matrículas heredadas equivalentes. También detecta las entregas iniciadas, sin fecha de fin y sin historial que el servicio considera activas para el vehículo. Si encuentra alguna inconsistencia, informa la cantidad y un identificador afectado y revierte V7 antes de cargar reservas. Una doble asignación en el historial vigente también revierte la migración.

El inicio y el cierre usan el mismo bloqueo de vehículo antes de cambiar el estado local. El inicio vuelve a consultar el historial vigente después de notificar a Pedidos, para que una respuesta tardía no reactive una entrega ya finalizada.

Pedidos puede aceptar una edición o cancelación mientras Entregas crea una reserva a partir de una lectura previa. Si un inicio confirma algunos pedidos antes de fallar, la entrega puede seguir `PLANIFICADO` con las reservas activas y algunos pedidos `EN_RUTA`. Resolver ambos casos requiere coordinación entre servicios y queda pendiente.

### Saneamiento previo a V7

1. Detener las instancias de Entregas que todavía escriben sin reservas y respaldar el esquema `entregas`.
2. Identificar todas las entregas que activan el diagnóstico con esta consulta.

   ```sql
   SELECT e.id_entrega, e.cod_matricula, e.fecha_inicio
   FROM entregas.entrega e
   WHERE e.fecha_inicio IS NOT NULL AND e.fecha_fin IS NULL
     AND NOT EXISTS (
         SELECT 1 FROM entregas.historico_estado_entregas h WHERE h.id_entrega = e.id_entrega
     )
   ORDER BY e.id_entrega;
   ```

3. Identificar las matrículas equivalentes que bloquean el índice único canónico.

   ```sql
   SELECT translate(regexp_replace(cod_matricula COLLATE "C", '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g'),
                    'abcdefghijklmnopqrstuvwxyz', 'ABCDEFGHIJKLMNOPQRSTUVWXYZ') AS matricula_canonica,
          array_agg(cod_matricula ORDER BY cod_matricula) AS matriculas
   FROM entregas.vehiculo
   GROUP BY 1
   HAVING COUNT(*) > 1
   ORDER BY matricula_canonica;
   ```

4. Contrastar cada registro con la evidencia operativa y acordar la corrección con el equipo responsable. Consolidar cada grupo de matrículas canónicas en un vehículo, actualizar sus referencias locales y recién entonces eliminar los registros redundantes. Reconstruir el historial con un único estado vigente y reconciliar las fechas de la entrega y el estado del vehículo. Registrar `EN_CURSO` si el recorrido sigue abierto, o `FINALIZADO` y su fecha de fin si el cierre está confirmado. Resolver cualquier asignación duplicada de pedido o matrícula entre entregas activas.
5. Volver a ejecutar ambas consultas. Una vez que devuelvan cero filas y se hayan resuelto los duplicados, reintentar Flyway. Verificar que las reservas correspondan a las entregas activas antes de reanudar el tráfico.

## Responsabilidades y coordinación

| Tarea | Responsabilidad |
|---|---|
| T13 y T14 | Modelar persistencia e historial por esquema. Acordar tipos de identificadores, referencias lógicas y catálogo de estados antes de cerrar migraciones. |
| T18 | Implementar en Pedidos el fallo idempotente y el tercer fallo. Confirmar contador, historial y registro del comando en una transacción. |
| T30 | Orquestar el inicio por parada, registrar el progreso y activar entrega y vehículo al confirmar todos los pedidos. |
| T31 | Confirmar la entrega exitosa en Pedidos y resolver la parada en Entregas con reconocimiento de duplicados. |
| T32 | Persistir motivo y fecha originales, notificar fuera de la transacción local y cerrar la parada tras el `2xx`. Una respuesta remota fallida conserva la parada `PENDIENTE` y su intención para reintentar. Permitir reprogramar cuando la entrega anterior esté cerrada, el pedido siga `PENDIENTE` y RN07 lo permita; la reprogramación crea otra parada y conserva la anterior. |
| T34 | Garantizar reservas exclusivas de pedidos y vehículos, y verificar el rollback ante carreras. |
| T35 | Despachar pendientes, mantener límites tras reinicios, recuperar reclamos vencidos y derivar a revisión los casos agotados o contradictorios. |

T03 y T04 mantienen la propiedad de las direcciones y las transiciones dentro de su servicio. T08 fija los esquemas y roles de migración separados. Los DTOs publicados por T09 ya transportan identificadores, motivo y fechas. La clave y la correlación viajan en cabeceras. T12 deberá validar el token y la autorización de servicio. T10 mantiene los PATCH internos fuera del Gateway.

**Observaciones para coordinar con Rivero.** En la rama de T14 revisada, `345c39f`, la migración preliminar vincula `parada.id_direccion` por FK a `entregas.direccion`, aunque T03/T04 la identifican como dirección de destino propiedad de Pedidos. También usa `BIGINT` para `nro_pedido`, mientras el DER y los DTOs publicados usan `Integer`, y registra `MANTENIMIENTO` y `BAJA` donde T04 define `EN_MANTENIMIENTO` y `DE_BAJA`. Acordar la referencia lógica, el tipo y los nombres con T14 antes de fijar las migraciones.

## Pruebas de aceptación

Usar PostgreSQL para verificar transacciones, carreras y unicidad. Para distinguir una caída previa al procesamiento de una respuesta perdida, el entorno de pruebas debe poder cortar la conexión después del commit remoto. Verificar los estados en ambos servicios y consultar las filas de historial, comandos y reservas.

| Condición inicial | Acción | Resultado esperado |
|---|---|---|
| Entrega planificada con dos pedidos pendientes y reservas activas | Iniciar y confirmar ambos pedidos | Dos efectos remotos únicos. Entrega `EN_CURSO` y vehículo `EN_VIAJE` en un único cambio local. |
| Segundo pedido sin confirmación después de iniciar el primero | Reanudar los comandos pendientes | Antes de reanudar, `PLANIFICADO` y `DISPONIBLE` con reservas. Al completar el segundo, activación única. |
| Parada pendiente y pedido en ruta | Confirmar éxito | Pedido `ENTREGADO` y parada `ENTREGADA`, con un solo historial de transición. |
| Parada pendiente y pedido en ruta con cero o un fallo | Registrar un fallo nuevo | Parada `FALLIDA`, pedido `PENDIENTE` e incremento de uno. |
| Parada `FALLIDA` en una entrega `EN_CURSO` y pedido `PENDIENTE` | Cerrar la entrega y replanificar el pedido | La parada fallida sigue en el historial; la nueva entrega crea otra parada y la validación acepta el pedido sin una entrega activa anterior. |
| Pedido en ruta con dos fallos y una tercera parada distinta | Registrar el tercer fallo y repetir el comando | Pedido `DEVUELTO`, contador `3` y tres paradas históricas. |
| Pedido con comando de fallo aplicado y con estado posterior distinto | Reenviar contenido idéntico y luego probar contenido divergente con la misma clave | El duplicado devuelve el estado y contador vigentes sin escrituras nuevas. El contenido divergente recibe el conflicto acordado. |
| Parada pendiente | Enviar duplicados en paralelo y repetir el ensayo con éxito y fallo en competencia | Un solo efecto para el duplicado. Un solo desenlace final en la segunda carrera. |
| Pedidos confirma y Entregas aún espera | Cortar la respuesta después del commit y reenviar | La parada converge sin duplicar historial ni contador. Probar tanto éxito como fallo. |
| Pedidos fuera de servicio | Agotar envío inicial y dos reintentos. Restaurar Pedidos durante la ventana diferida propuesta | Inicialmente `503` y parada `PENDIENTE`. Tras recuperar, se confirma una vez. Con caída persistente y presupuesto agotado, queda en revisión. |
| Entregas tiene un comando persistido | Reiniciar antes del primer envío, después del commit remoto o antes del commit local | Reanuda con la misma clave, conserva el presupuesto y converge si el remoto está disponible. |
| Dos planificaciones compiten por el mismo pedido o por el mismo vehículo | Ejecutar en paralelo, con casos separados por recurso | Una confirma. La otra devuelve `409` y no deja reservas parciales. |
| Dos planificaciones usan pedidos y vehículos independientes | Ejecutar en paralelo | Ambas confirman y cada entrega conserva sus reservas. |
| Inicio parcialmente confirmado con conflicto definitivo | Agotar la recuperación o recibir el conflicto definitivo | El comando queda en revisión. Entrega y vehículo conservan sus estados y sus reservas hasta reconciliar. |

## Vigencia y decisiones pendientes

| Categoría | Contenido |
|---|---|
| Reglas vigentes de T04 | Clave `parada-{codParada}-fallo`, hasta dos reintentos a 300 y 600 ms al resolver una parada, estado y contador vigentes para un fallo duplicado, tercer fallo a `DEVUELTO`, confirmación completa antes de activar el recorrido y `503` ante indisponibilidad persistente en la resolución. |
| Propuestas técnicas de T06 | Claves para inicio y entrega exitosa, registro por servicio, exclusión por parada, recuperación por reclamo con vencimiento y un bloque diferido para resolución de hasta tres envíos adicionales. Acordar intervalos, presupuesto de inicio y condiciones de intervención manual. |
| Coordinación con negocio y servicios propietarios | Aprobar `409` y código para payload incompatible, resolver los reenvíos tardíos de inicio y confirmaciones de otra parada, acordar qué hacer ante cancelación concurrente y definir cuándo remediar o liberar una entrega con inicio parcial. Coordinar las diferencias de T14 y los presupuestos de tiempo con T10 y T35. |
