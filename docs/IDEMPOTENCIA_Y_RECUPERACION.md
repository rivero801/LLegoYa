# Idempotencia y manejo de resultados inciertos

Entregas coordina transiciones que también actualizan Pedidos mediante HTTP. No hay una transacción distribuida entre ambos servicios: una solicitud puede actualizar Pedidos y perder su respuesta antes de que Entregas confirme el cambio local. El comportamiento documentado aquí corresponde al código y a las migraciones actuales.

## Persistencia de comandos

Pedidos registra las operaciones internas aplicadas en `pedidos.comando_aplicado`. La fila conserva tipo, pedido, entrega, parada, clave idempotente, payload relevante y resultado. Los cambios del pedido, su historial y el registro del comando se aplican juntos en una transacción local. Una repetición con la misma clave y contenido reconoce el comando previo y devuelve el estado/contador vigentes; una repetición incompatible se rechaza como conflicto.

Para los intentos fallidos, Entregas guarda primero la intención local en `entregas.parada` y crea una fila durable en `entregas.intento_fallido_pendiente` antes de llamar a Pedidos. La fila conserva la clave idempotente y el payload original para que un reenvío, incluso tras reiniciar el proceso, repita el mismo comando.

`cod_parada` y `clave_idempotencia` son únicos en la tabla pendiente: se admite una sola operación durable por parada. Los reintentos de esa operación reutilizan la fila, la clave y el payload; una nueva parada representa un intento de negocio distinto.

## Claves y resultados

Entregas envía estos comandos directos a Pedidos, fuera del API Gateway:

| Acción | Endpoint interno | `X-Idempotency-Key` |
|---|---|---|
| Inicio de ruta del pedido | `PATCH /pedidos/{id}/inicio-ruta` | `parada-{codParada}-inicio-ruta` |
| Entrega exitosa del pedido | `PATCH /pedidos/{id}/entrega` | `parada-{codParada}-entrega` |
| Intento fallido del pedido | `PATCH /pedidos/{id}/intento-fallido` | `parada-{codParada}-fallo` |

Las claves son específicas de una parada y una acción. Pedidos deduplica un reenvío cuando recibe la misma clave y el mismo payload; el resultado no se puede tratar como idempotente si cambian datos que forman parte del comando.

El intento fallido se persiste antes del envío remoto. Si Pedidos no responde o se pierde la respuesta, el endpoint devuelve `503` y la operación queda recuperable; el worker programado vuelve a reclamarla usando backoff y lease. Un motivo distinto no reemplaza el payload guardado. El ledger idempotente de Pedidos evita que el reenvío incremente otra vez el contador.

## Flujo y consistencia

### Inicio de una entrega

`PATCH /entregas/{id}/inicio` envía un comando de inicio por parada. Entregas cambia la entrega a `EN_CURSO` y el vehículo a `EN_VIAJE` solo después de confirmar todos los pedidos. Si una solicitud falla a mitad del recorrido, Pedidos puede tener algunos pedidos en `EN_RUTA` mientras Entregas conserva la entrega `PLANIFICADO` y el vehículo `DISPONIBLE`. Repetir el inicio reenvía los comandos con las mismas claves; Pedidos reconoce los ya aplicados.

### Entrega exitosa

Entregas notifica primero a Pedidos y, tras una respuesta exitosa, actualiza la parada a `ENTREGADA`. Si la respuesta se pierde después del commit remoto y antes del commit local, Entregas no conserva la fecha de entrega usada en el comando. Al repetir el endpoint genera una nueva fecha; como `fechaEntrega` forma parte del payload idempotente, Pedidos puede rechazar el reenvío con conflicto por payload distinto. La parada local puede quedar `PENDIENTE` aunque el pedido ya esté `ENTREGADO`. T35 agrega recuperación durable para el comando de intento fallido; este resultado incierto de entrega exitosa sigue fuera de ese alcance.

### Recuperación T35 del intento fallido

Antes de invocar a Pedidos, Entregas persiste el comando en `entregas.intento_fallido_pendiente`, además de la intención local ya registrada en la parada. La fila conserva pedido, entrega, parada, clave idempotente, payload JSON, estado, cantidad de envíos, próximo intento, lease de procesamiento y último error. El envío usa siempre `parada-{codParada}-fallo` y el mismo payload.

Si Pedidos no está disponible o se pierde la respuesta, el comando vuelve a `PENDING` con espera creciente y el endpoint responde `503`; un worker vuelve a reclamarlo. Si la respuesta remota se perdió después de aplicar el comando, el ledger idempotente de Pedidos reconoce la misma clave y el mismo contenido sin incrementar otra vez el contador. Solo después de confirmar la respuesta, Entregas cambia la parada a `FALLIDA` y marca la operación `COMPLETED`. Los errores de negocio definitivos quedan en `FAILED`. Una operación que quedó `PROCESSING` al reiniciarse el proceso se puede reclamar cuando vence su lease de dos minutos.

### Intento fallido

Entregas persiste motivo y fecha originales antes de notificar a Pedidos. Pedidos incrementa `cant_intentos_fallidos`: los intentos uno y dos devuelven el pedido a `PENDIENTE`; el tercero lo deja `DEVUELTO`. Tras la confirmación remota, Entregas cambia la parada a `FALLIDA`. Si falla la comunicación, el reintento debe mantener la clave, el motivo y la fecha para evitar duplicar el contador.

### Reintento de un pedido

Un nuevo intento de entrega crea una nueva fila `parada` para el pedido; las paradas anteriores conservan su desenlace. La nueva planificación comprueba que el pedido siga `PENDIENTE` y no tenga una parada asociada a una entrega `PLANIFICADO` o `EN_CURSO`.

## Concurrencia y reservas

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

## Límites implementados

- Para los intentos fallidos, la outbox y el scheduler de T35 retoman automáticamente los comandos pendientes tras reiniciar. Entregas no ofrece un endpoint público para consultar su estado ni para forzar un reintento manual.
- Para los comandos de inicio de ruta, la idempotencia depende de que el llamador vuelva a enviar la misma solicitud. Entregas no persiste esos comandos en la outbox de T35.
- Para el éxito, el cliente de Entregas no puede volver a enviar la fecha anterior: el endpoint la genera en el servidor y no se persiste antes de llamar a Pedidos. Un timeout después del commit remoto puede dejar un resultado que requiere reconciliación.
- El inicio puede dejar confirmaciones parciales en Pedidos; no existe compensación automática.
- Pedidos solo valida su estado `PENDIENTE` al editar o cancelar. No consulta las reservas creadas por Entregas; por ello un pedido planificado puede modificarse o cancelarse antes del inicio del recorrido.
- Cerrar una entrega requiere que todas sus paradas tengan resultado final. El cierre actual actualiza el estado del vehículo a `DISPONIBLE` o `EN_MANTENIMIENTO`, según el request.

Las tablas, endpoints y transiciones se detallan en [DER](DER.md), [contratos internos](CONTRATOS_INTERNOS.md) y [estados y transiciones](ESTADOS_Y_TRANSICIONES.md).
