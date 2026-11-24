# T45 — Casos de pedido y trazabilidad

## Propósito y alcance

Este documento explica cómo se registran y siguen los pedidos en LlegoYa, con foco en RN01, en la diferencia entre el historial de estados y el contador de intentos fallidos, y en la consulta pública de seguimiento (F10). Está escrito a partir del comportamiento presente en `pedidos-service`, sus contratos compartidos y las pruebas T18, T20 y T38.

La trazabilidad tiene dos preguntas distintas que responder:

1. **¿En qué situación se encuentra el pedido ahora?** Se consulta el estado vigente.
2. **¿Cómo llegó hasta esa situación?** Se consulta el historial cronológico, que conserva las transiciones anteriores.

El contador de intentos fallidos responde una tercera pregunta: **¿cuántos fallos de entrega reales fueron confirmados para este pedido?** No sustituye al historial ni cuenta los reenvíos de red.

## Responsabilidades y datos

`pedidos-service` es dueño del pedido, de su dirección de destino, del token de seguimiento, del contador de fallos y del historial de estados. Entregas es quien conoce la parada y el resultado observado por el repartidor. Cuando una parada termina fallida, Entregas notifica a Pedidos mediante el endpoint interno `PATCH /pedidos/{id}/intento-fallido`.

En el modelo del pedido intervienen estos datos:

| Dato | Significado | Cómo cambia |
|---|---|---|
| Estado vigente | Situación actual (`PENDIENTE`, `EN_RUTA`, `ENTREGADO`, `DEVUELTO` o `CANCELADO`). | Se determina por el estado asociado al registro vigente del pedido. |
| Historial de estados | Una fila por cada período en un estado, con `fechaInicio` y `fechaFin`. | Al transicionar, se cierra la fila vigente y se agrega la nueva con `fechaFin = null`. |
| `cantIntentosFallidos` | Fallos de entrega confirmados por paradas diferentes. | Empieza en cero y aumenta una vez por cada comando nuevo de fallo aceptado. |
| `ComandoPedidoAplicado` | Evidencia/idempotencia del comando recibido por parada y tipo. | Permite reconocer una repetición sin volver a ejecutar el efecto. |
| Token de seguimiento | Secreto aleatorio asociado al pedido. | Se genera al crear el pedido y se entrega en la respuesta de alta. |
| `fechaCreacion` | Instante original en que se registró el pedido. | No cambia con las transiciones posteriores. |

El historial se guarda en `HISTORICO_ESTADO_PEDIDO`; el contador vive en el agregado `Pedido`. El registro de comando permite distinguir una notificación repetida de un nuevo fallo real. Son datos relacionados, pero representan conceptos diferentes.

## RN01: fallo de entrega y reprogramación

Al crear un pedido, se inicia en `PENDIENTE`, el contador vale `0` y se abre el primer intervalo del historial. Al comenzar una entrega, el pedido pasa a `EN_RUTA`. Si una parada se resuelve como fallida, Entregas envía a Pedidos el identificador de entrega, el código de parada, un motivo y la fecha del intento. El comando requiere la cabecera `X-Idempotency-Key` con el formato `parada-{codParada}-fallo`.

Para una **parada nueva**, Pedidos exige que el pedido esté `EN_RUTA`, que la entrega coincida con la asignada y que no se haya alcanzado ya el máximo. En una misma transacción incrementa el contador, libera la entrega actual del pedido, registra la transición y conserva la identidad del comando aplicado. Si el nuevo total es menor que tres, el pedido vuelve a `PENDIENTE` para poder ser planificado en otra entrega. Al llegar a tres, pasa a `DEVUELTO`, estado final.

Una repetición idéntica del comando de esa misma parada devuelve el resultado actual sin incrementar el contador ni duplicar el efecto. Si la parada ya está asociada a un contenido distinto (pedido, entrega, clave, motivo o fecha), el servicio responde `409 TRANSICION_ESTADO_INVALIDA`. Una parada nueva que intente fallar un pedido fuera de `EN_RUTA` también se rechaza con `409`.

La respuesta interna de fallo contiene el número de pedido, el estado actual y el contador actual. Para errores de validación (por ejemplo, comando incompleto o clave incorrecta) se utiliza `400 SOLICITUD_INVALIDA`; para pedido inexistente, `404 RECURSO_NO_ENCONTRADO`; para una transición o identidad incompatible, `409 TRANSICION_ESTADO_INVALIDA`.

### Diagrama: intento de entrega frente a reintento técnico

```mermaid
flowchart TD
    A["Fallo real en una parada nueva"] --> B["Entregas persiste motivo y fecha del intento"]
    B --> C["Envía PATCH a Pedidos con la clave de esa parada"]
    C --> D{"¿Pedidos confirmó el comando?"}
    D -->|Primer procesamiento| E["Suma un intento y registra la transición"]
    E --> F{"¿Cuál es el contador resultante?"}
    F -->|Uno o dos| G["Pedido PENDIENTE; puede reprogramarse"]
    F -->|Tres| H["Pedido DEVUELTO; no se reprograma"]
    D -->|Timeout o respuesta perdida| I["Reenvía el mismo comando y payload"]
    I --> J{"¿La parada ya fue registrada?"}
    J -->|Mismo contenido| K["Devuelve el resultado actual sin duplicar el efecto"]
    J -->|No existe| C
    J -->|Contenido diferente| L["409; revisar el conflicto"]
```

El diagrama separa dos contadores implícitos que no deben confundirse. El **intento de entrega** es un evento de negocio: una parada distinta terminó fallida y Pedidos lo confirmó. El **reintento técnico** es el reenvío de la misma petición porque hubo timeout, desconexión o respuesta perdida. Este último conserva clave y contenido, y no aumenta `cantIntentosFallidos` si el primer envío ya se había aplicado.

### Ejemplo concreto de tres fallos

| Evento | Estado previo | Contador antes → después | Estado posterior | Registro nuevo |
|---|---|---:|---|---|
| Alta de pedido | — | 0 → 0 | `PENDIENTE` | `PENDIENTE` vigente |
| Inicio de entrega 70 | `PENDIENTE` | 0 → 0 | `EN_RUTA` | Se cierra `PENDIENTE`; se abre `EN_RUTA` |
| Fallo confirmado en parada 501 | `EN_RUTA` | 0 → 1 | `PENDIENTE` | Se cierra `EN_RUTA`; se abre `PENDIENTE` |
| Reenvío técnico del comando 501 | `PENDIENTE` | 1 → 1 | `PENDIENTE` | Ninguna transición nueva |
| Inicio de otra entrega | `PENDIENTE` | 1 → 1 | `EN_RUTA` | Se cierra `PENDIENTE`; se abre `EN_RUTA` |
| Fallo confirmado en parada 614 | `EN_RUTA` | 1 → 2 | `PENDIENTE` | Se cierra `EN_RUTA`; se abre `PENDIENTE` |
| Inicio de otra entrega | `PENDIENTE` | 2 → 2 | `EN_RUTA` | Se cierra `PENDIENTE`; se abre `EN_RUTA` |
| Fallo confirmado en parada 728 | `EN_RUTA` | 2 → 3 | `DEVUELTO` | Se cierra `EN_RUTA`; se abre `DEVUELTO` |
| Reenvío técnico del comando 728 | `DEVUELTO` | 3 → 3 | `DEVUELTO` | No duplica el historial ni el contador |

Los códigos de parada son ilustrativos. En una ejecución real, cada fallo nuevo corresponde a la parada que Entregas persistió y notificó. La parada histórica de una entrega anterior no desaparece cuando el pedido vuelve a planificarse.

## Historial frente a contador

El historial y el contador tienen distinta granularidad:

- **El historial sigue estados**, no intentos. Puede incluir varios períodos `PENDIENTE` y `EN_RUTA`, además de una cancelación, entrega o devolución.
- **El contador sigue fallos aceptados**, no estados. Solo aumenta en el procesamiento de un fallo nuevo, confirmado por Pedidos.
- **El log de comandos sigue identidad de operaciones**, para que reenvíos del mismo fallo sean seguros y verificables.

Por eso no se calcula el contador contando filas históricas: una fila `EN_RUTA` no prueba por sí sola que se haya intentado una entrega, y una repetición técnica no debe crear otra fila. Tampoco se reconstruye el estado actual contando los fallos: una transición exitosa puede cerrar el recorrido en `ENTREGADO`, y una cancelación crea `CANCELADO` sin modificar el contador.

Los registros del historial usan intervalos semiabiertos en la práctica: una transición establece `fechaFin` en el período anterior y crea otro con `fechaInicio` igual al instante de transición y `fechaFin` nulo. La fila con `fechaFin = null` es la vigente. La consulta del historial devuelve los eventos en orden ascendente por `fechaInicio`, desempata por `idHistoricoEstado` ascendente y entrega cada estado junto con ambas fechas. La consulta de servicio no mezcla este listado con datos personales del destinatario.

### Ejemplo de historial legible

Supongamos que el pedido se creó el 20 de noviembre, falló dos entregas y luego se entregó:

| Estado | Desde | Hasta | Interpretación |
|---|---|---|---|
| `PENDIENTE` | 20 nov. 09:00 | 20 nov. 10:00 | Registrado y esperando planificación |
| `EN_RUTA` | 20 nov. 10:00 | 20 nov. 12:15 | Primera salida |
| `PENDIENTE` | 20 nov. 12:15 | 20 nov. 13:10 | Primer fallo confirmado; contador 1 |
| `EN_RUTA` | 20 nov. 13:10 | 20 nov. 16:40 | Segunda salida |
| `PENDIENTE` | 20 nov. 16:40 | 21 nov. 08:20 | Segundo fallo confirmado; contador 2 |
| `EN_RUTA` | 21 nov. 08:20 | 21 nov. 09:05 | Tercera salida |
| `ENTREGADO` | 21 nov. 09:05 | — | Entrega confirmada; el contador queda en 2 |

La fecha de creación sigue siendo `20 nov. 09:00` aunque el estado vigente y el último intervalo hayan cambiado. La tabla es ilustrativa; los instantes de ejemplo no son datos de una ejecución de prueba.

## Casos principales de pedido

| Caso | Condición y resultado esperado | Efecto en la trazabilidad |
|---|---|---|
| Alta | Se valida el depósito y se crea dirección/pedido; respuesta `201 Created`. | `fechaCreacion`, contador 0, token aleatorio y primer período `PENDIENTE`. |
| Modificación | Solo mientras está `PENDIENTE`; se reemplazan datos editables y dirección. | No crea transición ni incrementa contador. La operación revisa nuevamente el estado bajo bloqueo en la escritura. |
| Cancelación | Solo en `PENDIENTE`; si se acepta, devuelve `200`. Otro estado produce `409`. | Cierra el período vigente y abre `CANCELADO`; no borra períodos previos ni cambia el contador. |
| Inicio de ruta | Notificación interna de Entregas; pedido pasa a `EN_RUTA`. | Cierra el estado previo y abre `EN_RUTA`. El comando utiliza clave por parada y tipo. |
| Entrega exitosa | Pedido en ruta; pasa a `ENTREGADO`. | Cierra `EN_RUTA`, abre `ENTREGADO`; no incrementa fallos. |
| Fallo 1 o 2 | Pedido en ruta y parada nueva; pasa a `PENDIENTE`. | Incrementa contador y registra la transición; queda elegible para una planificación posterior sujeta a las reglas de Entregas. |
| Fallo 3 | Pedido en ruta, contador 2 y parada nueva; pasa a `DEVUELTO`. | Incrementa a 3 y abre estado final `DEVUELTO`. |
| Duplicado idéntico | Llega de nuevo un comando aplicado con la misma identidad y contenido. | Devuelve el estado y contador vigentes, sin filas ni incremento adicionales. |
| Repetición divergente | Misma parada con contenido diferente o transición incompatible. | Devuelve conflicto; se conserva el comando ya aplicado para facilitar reconciliación. |

La cancelación bloquea la fila del pedido y valida el estado dentro de la transacción de escritura, evitando que una transición concurrente cree una segunda fila vigente. La garantía de T16 se basa en el estado registrado como `PENDIENTE`; la detección de una reserva `PLANIFICADO` en otro servicio requiere coordinación entre servicios y no se debe presentar como una consulta remota que este endpoint realice actualmente.

## Historial administrativo y seguimiento público (F10)

Hay dos consultas con objetivos y niveles de detalle distintos:

| Consulta | Ruta | Acceso | Respuesta | Uso |
|---|---|---|---|---|
| Historial de estados | `GET /pedidos/{id}/historial-estados` | Rol `OPERADOR_LOGISTICO` | Lista cronológica de estado, `fechaInicio` y `fechaFin`; sin datos personales del destinatario. | Auditoría operativa y explicación de transiciones. |
| Seguimiento | `GET /seguimiento/{token}` | Acceso público (`Access.PUBLIC` en `ApiPolicy`) | `nroPedido`, estado vigente y `fechaCreacion`. | Permitir al destinatario consultar el estado sin cuenta operativa. |

El endpoint público valida que el token no sea nulo ni esté en blanco (`400 SOLICITUD_INVALIDA`). Si no existe coincidencia, responde `404 RECURSO_NO_ENCONTRADO`. Con token válido consulta el pedido por igualdad exacta y devuelve `SeguimientoPedidoResponse`; no devuelve dirección, coordenadas, destinatario, valor, fragilidad, contador ni historial completo. El estado se toma del estado vigente del pedido y la fecha de creación es la original, no el inicio del último estado.

Al crear el pedido, el token se produce con `SecureRandom` a partir de 32 bytes y se codifica Base64 URL-safe sin padding. La columna tiene restricción única y longitud máxima de 128 caracteres. La respuesta de alta entrega el token una vez para que el cliente lo conserve y comparta por el canal previsto.

### Seguridad del seguimiento público

La ruta `GET /seguimiento/{token}` está declarada con acceso `PUBLIC` en `ApiPolicy`: no requiere un rol funcional ni una cuenta de operador. El control de acceso es la posesión del token. Por lo tanto, el token debe tratarse como una credencial secreta y cualquier persona que lo obtenga puede consultar el resumen del pedido.

La implementación reduce el riesgo de adivinarlo generando 32 bytes aleatorios con `SecureRandom` (256 bits antes de codificar) y almacenando el resultado en una columna única. La consulta compara el token recibido con el valor persistido. Los tokens vacíos se rechazan con `400 SOLICITUD_INVALIDA`; uno que no corresponde a un pedido devuelve `404 RECURSO_NO_ENCONTRADO`.

La respuesta aplica minimización de datos: expone solo `nroPedido`, estado vigente y `fechaCreacion`. No entrega nombre del destinatario, dirección, coordenadas, valor declarado, fragilidad, contador de intentos ni la secuencia completa del historial. Para consultar el historial detallado se usa otra ruta, protegida por el rol `OPERADOR_LOGISTICO`.

Como el token viaja en la ruta, puede quedar registrado en historial del navegador, logs de proxy o servidor, herramientas de monitoreo y capturas de pantalla. Para preservar su confidencialidad:

- Compartir el enlace únicamente con el destinatario por un canal privado y no publicar el token en tickets, chats abiertos, analítica o capturas.
- Usar HTTPS en los entornos desplegados para proteger el token durante el transporte.
- Configurar proxy, gateway, servidor y monitoreo para omitir o redactar el segmento `/seguimiento/{token}` en los logs y limitar quién puede acceder a esos registros.
- Evitar que páginas de seguimiento carguen recursos de terceros que puedan recibir la URL como `Referer`.

Estos últimos puntos son recomendaciones operativas: el código revisado genera y valida el token y limita la respuesta, pero no implementa rotación, expiración, revocación ni rate limiting específico para esta ruta. Si esos controles son requisitos del despliegue, deben definirse y configurarse explícitamente en la capa correspondiente.

### Ejemplos HTTP

Alta (fragmento de respuesta):

```http
HTTP/1.1 201 Created
Location: /pedidos/101
Content-Type: application/json
```

```json
{
  "pedido": {
    "nroPedido": 101,
    "estado": "PENDIENTE",
    "fechaCreacion": "2026-11-20T09:00:00Z",
    "cantIntentosFallidos": 0
  },
  "tokenSeguimiento": "<token-aleatorio-entregado-al-cliente>"
}
```

Seguimiento público:

```http
GET /seguimiento/<token-aleatorio-entregado-al-cliente>
```

```json
{
  "nroPedido": 101,
  "estado": "EN_RUTA",
  "fechaCreacion": "2026-11-20T09:00:00Z"
}
```

El JSON muestra la forma del contrato; el valor entre ángulos no es un token real. La respuesta no comunica el historial ni el número de intentos. Si se requiere explicar cada evento, el endpoint de historial es administrativo y necesita el rol correspondiente.

## Errores y lectura para soporte

| HTTP / código | Lectura | Qué revisar |
|---|---|---|
| `400 SOLICITUD_INVALIDA` | Falta token público o el comando interno no cumple validaciones. | Formato del token/payload y cabeceras requeridas. |
| `404 RECURSO_NO_ENCONTRADO` | No hay pedido con ese ID o token. | ID/token utilizado y si el alta se confirmó. No asumir que un token parecido identifica el pedido. |
| `409 TRANSICION_ESTADO_INVALIDA` | Estado no compatible, entrega incorrecta o comando divergente. | Estado vigente, entrega/parada asociadas, clave y contenido del comando ya guardado. |
| `503` al resolver una parada desde Entregas | Pedidos no confirmó el efecto dentro del intento síncrono. | Entregas conserva la parada pendiente y la intención original para su mecanismo de reintento; comprobar si Pedidos pudo haber aplicado el comando antes de perderse la respuesta. |

Un `503` o timeout no prueba que el efecto remoto no haya ocurrido. La recuperación debe reenviar la misma clave y payload y dejar que la idempotencia determine si corresponde aplicar o reconocer. Crear una clave nueva para repetir la misma parada elimina esa protección y puede convertir un reintento técnico en una operación distinta.

## Pruebas relacionadas y alcance de la evidencia

Las pruebas de T18 cubren el procesamiento idempotente del fallo, el contador y el umbral que conduce a `DEVUELTO`, junto con el registro del comando. T20 verifica la consulta cronológica del historial, incluido el desempate determinista de fechas iguales en persistencia. T38 agrega pruebas unitarias de servicio para historial y seguimiento: existencia/no existencia, token obligatorio, estado vigente y conservación de la fecha original de creación. Las pruebas HTTP de pedidos complementan la cobertura de contrato y autorización.

Estas pruebas respaldan el comportamiento descrito, pero no convierten el documento en garantía de una política operativa de retención de logs: esa configuración depende del despliegue. Tampoco afirman que el tracking público exponga un historial detallado; hoy expone solo el resumen del DTO señalado.

## Referencias de implementación

- `pedidos-service/src/main/java/backend/llegoya/pedidos/service/PedidoWriter.java`: alta, cancelación, transiciones, contador e idempotencia.
- `pedidos-service/src/main/java/backend/llegoya/pedidos/service/PedidoService.java`: consultas de historial y seguimiento.
- `pedidos-service/src/main/java/backend/llegoya/pedidos/entity/Pedido.java` y `HistoricoEstadoPedido.java`: datos persistidos.
- `pedidos-service/src/main/java/backend/llegoya/pedidos/repository/HistoricoEstadoPedidoRepository.java`: orden cronológico con desempate por ID.
- `pedidos-service/src/main/java/backend/llegoya/pedidos/api/PedidoController.java`: rutas, roles y contratos HTTP.
- `llegoya-commons/src/main/java/backend/llegoya/commons/security/ApiPolicy.java`: política pública para seguimiento y reglas de acceso.
- `docs/ESTADOS_Y_TRANSICIONES.md`, `docs/CONTRATOS_INTERNOS.md` y `docs/API_PEDIDOS_T16.md`: documentación funcional relacionada.
