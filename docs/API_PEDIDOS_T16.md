# Edición y cancelación de pedidos (T16)

`pedidos-service` permite modificar y cancelar pedidos mientras su estado actual sea `PENDIENTE`. Ambas operaciones requieren el rol `OPERADOR_LOGISTICO`, según la política JWT de T12.

## Modificar un pedido

`PUT /pedidos/{id}` reemplaza los datos editables del pedido: depósito, destinatario, peso, volumen, valor declarado, fragilidad y dirección de destino. Usa el mismo formato y reglas de validación que el alta. El depósito debe existir y estar activo en `entregas-service`.

La operación responde `200 OK` con el pedido actualizado. Responde `404` si el pedido no existe, `400` si los datos no son válidos, `404` o `422` si el depósito no se puede usar, `503` si `entregas-service` no está disponible y `409 TRANSICION_ESTADO_INVALIDA` si el pedido no está `PENDIENTE`.

El servicio vuelve a comprobar el estado dentro de la transacción de escritura, con bloqueo pesimista, para evitar aplicar una edición concurrente con una transición de estado.

## Cancelar un pedido

`PATCH /pedidos/{id}/cancelacion` no requiere cuerpo. Si el pedido está `PENDIENTE`, cierra su registro de estado vigente, agrega `CANCELADO` al historial y responde `200 OK` con el pedido actualizado. Si no existe, responde `404`; si el estado vigente no es `PENDIENTE` —incluido `EN_RUTA`— responde `409 TRANSICION_ESTADO_INVALIDA` sin modificar el historial.

La cancelación también usa bloqueo pesimista para impedir que dos transiciones concurrentes creen más de un estado vigente.

## Pedidos incluidos en una entrega planificada

Pedidos comprueba el estado comercial vigente, pero no consulta si Entregas ya creó una parada para ese pedido. Por eso, un pedido que está en una entrega `PLANIFICADO` todavía puede modificarse o cancelarse mientras su estado comercial siga `PENDIENTE`. La planificación vuelve a validar los datos al crear una entrega; los cambios posteriores a la planificación no se sincronizan automáticamente entre servicios.
