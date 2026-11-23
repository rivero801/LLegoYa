# Edición y cancelación de pedidos (T16)

`pedidos-service` permite modificar y cancelar pedidos mientras su estado actual sea `PENDIENTE`. Ambas operaciones requieren el rol `OPERADOR_LOGISTICO`, según la política JWT de T12.

## Modificar un pedido

`PUT /pedidos/{id}` reemplaza los datos editables del pedido: depósito, destinatario, peso, volumen, valor declarado, fragilidad y dirección de destino. Usa el mismo formato y reglas de validación que el alta. El depósito debe existir y estar activo en `entregas-service`.

La operación responde `200 OK` con el pedido actualizado. Responde `404` si el pedido no existe, `400` si los datos no son válidos, `404` o `422` si el depósito no se puede usar, `503` si `entregas-service` no está disponible y `409 TRANSICION_ESTADO_INVALIDA` si el pedido no está `PENDIENTE`.

El servicio vuelve a comprobar el estado dentro de la transacción de escritura, con bloqueo pesimista, para evitar aplicar una edición concurrente con una transición de estado.

## Cancelar un pedido

`PATCH /pedidos/{id}/cancelacion` no requiere cuerpo. Si el pedido está `PENDIENTE`, cierra su registro de estado vigente, agrega `CANCELADO` al historial y responde `200 OK` con el pedido actualizado. Si no existe, responde `404`; si el estado vigente no es `PENDIENTE` —incluido `EN_RUTA`— responde `409 TRANSICION_ESTADO_INVALIDA` sin modificar el historial.

La cancelación también usa bloqueo pesimista para impedir que dos transiciones concurrentes creen más de un estado vigente.

## Limitación de pedidos planificados

El contrato de estados también prohíbe cancelar un pedido ya reservado por una entrega `PLANIFICADO`. En ese estado, el pedido todavía figura como `PENDIENTE`. El servicio de Pedidos no cuenta actualmente con un endpoint de Entregas para consultar esa asignación, por lo que este módulo aplica la regla del alcance T16 sobre el estado registrado del pedido y rechaza estados distintos de `PENDIENTE`. La verificación de reservas entre servicios requiere un contrato y una tarea de integración propios.
