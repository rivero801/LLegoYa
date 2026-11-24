# Idempotencia y manejo de resultados inciertos

Entregas coordina transiciones que también actualizan Pedidos mediante HTTP. No hay una transacción distribuida entre ambos servicios: una solicitud puede actualizar Pedidos y perder su respuesta antes de que Entregas confirme el cambio local. El comportamiento documentado aquí corresponde al código y a las migraciones actuales.

## Persistencia de comandos

Pedidos registra las operaciones internas aplicadas en `pedidos.comando_aplicado`. La fila conserva tipo, pedido, entrega, parada, clave idempotente, payload relevante y resultado. Los cambios del pedido, su historial y el registro del comando se aplican juntos en una transacción local. Una repetición con la misma clave y contenido reconoce el comando previo y devuelve el estado/contador vigentes; una repetición incompatible se rechaza como conflicto.

Entregas conserva en `entregas.parada` el motivo y la fecha de intento cuando recibe un fallo. Persiste esa intención antes de invocar Pedidos y la reutiliza ante un reintento de la misma operación. No existe una tabla de outbox/comandos pendientes en Entregas ni un proceso en segundo plano que recupere automáticamente operaciones tras reinicio.

## Claves y resultados

Entregas envía estos comandos directos a Pedidos, fuera del API Gateway:

| Acción | Endpoint interno | `X-Idempotency-Key` |
|---|---|---|
| Inicio de ruta del pedido | `PATCH /pedidos/{id}/inicio-ruta` | `parada-{codParada}-inicio-ruta` |
| Entrega exitosa del pedido | `PATCH /pedidos/{id}/entrega` | `parada-{codParada}-entrega` |
| Intento fallido del pedido | `PATCH /pedidos/{id}/intento-fallido` | `parada-{codParada}-fallo` |

Las claves son específicas de una parada y una acción. Pedidos deduplica un reenvío cuando recibe la misma clave y el mismo payload; el resultado no se puede tratar como idempotente si cambian datos que forman parte del comando.

El fallo de una parada usa un envío inicial y hasta dos reintentos inmediatos con esperas de 300 ms y 600 ms. Si Pedidos no confirma el resultado, Entregas responde con indisponibilidad y la parada continúa `PENDIENTE` con su intención de fallo guardada. No hay reintento diferido automático: quien llama debe volver a solicitar la operación. Un motivo distinto para una intención ya registrada no sustituye el payload original.

## Flujo y consistencia

### Inicio de una entrega

`PATCH /entregas/{id}/inicio` envía un comando de inicio por parada. Entregas cambia la entrega a `EN_CURSO` y el vehículo a `EN_VIAJE` solo después de confirmar todos los pedidos. Si una solicitud falla a mitad del recorrido, Pedidos puede tener algunos pedidos en `EN_RUTA` mientras Entregas conserva la entrega `PLANIFICADO` y el vehículo `DISPONIBLE`. Repetir el inicio reenvía los comandos con las mismas claves; Pedidos reconoce los ya aplicados.

### Entrega exitosa

Entregas notifica primero a Pedidos y, tras una respuesta exitosa, actualiza la parada a `ENTREGADA`. Si la respuesta se pierde después del commit remoto y antes del commit local, Entregas no conserva la fecha de entrega usada en el comando. Al repetir el endpoint genera una nueva fecha; como `fechaEntrega` forma parte del payload idempotente, Pedidos puede rechazar el reenvío con conflicto por payload distinto. La parada local puede quedar `PENDIENTE` aunque el pedido ya esté `ENTREGADO`. Este resultado incierto no tiene recuperación automática implementada.

### Intento fallido

Entregas persiste motivo y fecha originales antes de notificar a Pedidos. Pedidos incrementa `cant_intentos_fallidos`: los intentos uno y dos devuelven el pedido a `PENDIENTE`; el tercero lo deja `DEVUELTO`. Tras la confirmación remota, Entregas cambia la parada a `FALLIDA`. Si falla la comunicación, el reintento debe mantener la clave, el motivo y la fecha para evitar duplicar el contador.

### Reintento de un pedido

Un nuevo intento de entrega crea una nueva fila `parada` para el pedido; las paradas anteriores conservan su desenlace. La nueva planificación comprueba que el pedido siga `PENDIENTE` y no tenga una parada asociada a una entrega `PLANIFICADO` o `EN_CURSO`.

## Límites implementados

- No hay worker, scheduler, outbox ni cola de revisión que retome comandos de Entregas tras reiniciar.
- La idempotencia distribuida depende de que el llamador vuelva a enviar la misma solicitud. Entregas no ofrece un endpoint para consultar o reanudar una operación pendiente por clave.
- Para el éxito, el cliente de Entregas no puede volver a enviar la fecha anterior: el endpoint la genera en el servidor y no se persiste antes de llamar a Pedidos. Un timeout después del commit remoto puede dejar un resultado que requiere reconciliación.
- El inicio puede dejar confirmaciones parciales en Pedidos; no existe compensación automática.
- La verificación de pedido reservado consulta las paradas activas, pero no está protegida por una restricción única en PostgreSQL. Dos planificaciones simultáneas pueden superar la consulta previa.
- Pedidos solo valida su estado `PENDIENTE` al editar o cancelar. No consulta las reservas creadas por Entregas; por ello un pedido planificado puede modificarse o cancelarse antes del inicio del recorrido.
- Cerrar una entrega requiere que todas sus paradas tengan resultado final. El cierre actual actualiza el estado del vehículo a `DISPONIBLE` o `EN_MANTENIMIENTO`, según el request.

Las tablas, endpoints y transiciones se detallan en [DER](DER.md), [contratos internos](CONTRATOS_INTERNOS.md) y [estados y transiciones](ESTADOS_Y_TRANSICIONES.md).
