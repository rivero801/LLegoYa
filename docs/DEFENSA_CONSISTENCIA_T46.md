# Defensa de consistencia y recuperación — T46

Este documento describe el comportamiento implementado por `entregas-service`, `pedidos-service` y `api-gateway`, y ofrece una demostración local de recuperación ante una caída de Pedidos. No existe una transacción distribuida entre los dos servicios: cada uno confirma sus cambios en su propio esquema y coordina el siguiente paso por HTTP.

## Mecanismos de consistencia

| Operación | Identidad y protección | Repetición HTTP | Resultado ante conflicto |
|---|---|---|---|
| Planificación y reservas | `reserva_pedido_activa.nro_pedido` es PK; `reserva_vehiculo_activa.matricula_canonica` es PK. Entregas bloquea y vuelve a validar el vehículo, inserta entrega, paradas y reservas en una transacción. | Un pedido o vehículo ya reservado no recibe otra reserva. La segunda planificación no reproduce la respuesta original: se rechaza. | `409 PEDIDO_YA_COMPROMETIDO` o `409 VEHICULO_NO_DISPONIBLE`; se revierte la planificación perdedora. |
| Inicio de recorrido | Por parada, Entregas envía `X-Idempotency-Key: parada-{codParada}-inicio-ruta`. Pedidos registra `(cod_parada, tipo)` en `comando_aplicado` dentro de la transacción de pedido e historial. | El mismo comando devuelve `200` y el estado vigente de Pedidos sin crear otra transición. | Contenido o transición incompatibles: `409`. Si falla una notificación intermedia, la entrega permanece `PLANIFICADO`, aunque Pedidos puede conservar pedidos ya iniciados; repetir el inicio reenvía las mismas claves. No hay compensación automática. |
| Intento fallido de una parada (T35) | Entregas guarda la intención y `intento_fallido_pendiente` con clave `parada-{codParada}-fallo` y payload fijo. `cod_parada` y `clave_idempotencia` son únicos. Pedidos protege el efecto con `comando_aplicado (cod_parada, tipo)`. | Un reenvío idéntico devuelve `200` sin incrementar de nuevo `cant_intentos_fallidos`. La solicitud pública usa el mismo `codParada` y motivo; Entregas reutiliza internamente la clave y la fecha persistida. | Un payload divergente o una transición inválida devuelve `409`. Si Pedidos no confirma, Entregas deja la intención pendiente y responde `503`; el worker retoma la operación. |
| Entrega exitosa en parada | Clave interna `parada-{codParada}-entrega` y ledger de Pedidos. Entregas marca `ENTREGADA` después del `2xx`. | Si la parada ya quedó localmente `ENTREGADA`, repetir el endpoint devuelve ese resultado sin otro llamado remoto. | Existe una ventana no resuelta: si Pedidos confirma y se pierde la respuesta antes del commit local, Entregas no persiste la fecha enviada. El siguiente intento genera otra `fechaEntrega`; como forma parte del payload idempotente, Pedidos puede responder `409` y la parada quedar localmente `PENDIENTE`. T35 no incorpora esta operación a la outbox. |
| Cierre de entrega | Una transacción local bloquea el vehículo, exige `EN_CURSO`, comprueba que todas las paradas sean finales, cierra el historial, cambia el vehículo y libera las reservas. | El segundo cierre no genera otro historial ni vuelve a liberar recursos. No devuelve el mismo `200`: la condición `EN_CURSO` ya no se cumple. | `409 TRANSICION_ESTADO_INVALIDA`. El cierre no notifica a Pedidos. |

### Límites de la garantía

- La reserva evita dos asignaciones activas mediante claves primarias en la base y revalidación bajo bloqueo; no ofrece una clave HTTP de idempotencia ni devuelve la entrega anterior ante una repetición.
- La outbox durable cubre el intento fallido T35. El inicio de ruta admite repetición por ledger, pero no guarda comandos pendientes en Entregas. La entrega exitosa tampoco tiene outbox y conserva el riesgo de resultado remoto incierto descrito arriba.
- Para el intento fallido, el payload original contiene `idEntrega`, `codParada`, motivo normalizado y `fechaIntento` truncada a microsegundos. Cada reenvío del worker usa la misma fila, fecha, motivo y clave.
- La escritura del pedido, su historial y el ledger de Pedidos es atómica dentro de `pedidos`. La intención y la fila outbox de Entregas se guardan juntas dentro de `entregas`; la llamada HTTP ocurre después de esa transacción. Tras una respuesta remota exitosa, Entregas confirma la parada y marca la outbox `COMPLETED` en operaciones locales cortas.

## Timeouts, reintentos y errores

| Enlace | Configuración implementada |
|---|---|
| Cliente → `api-gateway` → servicio | Gateway: conexión de `1000 ms`, espera de respuesta `5 s`. No tiene política de reintento configurada. Un timeout de respuesta se expone como `504`; un fallo de conexión como `5xx`. |
| `entregas-service` ↔ `pedidos-service` | El cliente técnico usa conexión `2 s` y lectura `5 s`. Obtener el token técnico usa conexión `3 s` y lectura `5 s`. La identidad es un cliente Keycloak con `INTERNAL_SERVICE`. |
| Registro de intento fallido en Pedidos | `PedidosClient` realiza hasta **3 envíos** (uno inicial y dos reintentos), con esperas de `300 ms` y `600 ms` ante `ResourceAccessException` o respuesta `502/503/504`. La indisponibilidad pasa a Entregas como `503`. Los `400`, `404` y `409` son errores de negocio y no se repiten en ese bucle. |
| Circuit breaker Entregas → Pedidos | Ventana de 10 llamadas, mínimo 5 para evaluar, umbral de fallos del 50%, 30 s en abierto y hasta 3 llamadas en semiabierto. Solo cuenta como fallo una `ExternalServiceUnavailableException`. |
| Outbox T35 | El scheduler consulta cada `15 s` por defecto. Usa lease de `2 min` y backoff de `5, 10, 20, 40, 80, 160` hasta `300 s`. Errores de negocio pasan a `FAILED`; errores transitorios vuelven a `PENDING`. |
| OSRM, Open-Meteo y Nominatim | Solo intervienen durante planificación. Sus timeouts predeterminados configurados son conexión `2 s` y lectura `5 s`; Nominatim está deshabilitado por defecto. No forman parte del reintento de la outbox T35. |

El reintento de Pedidos aplica específicamente al registro del intento fallido. No se debe extender esa política a inicio, entrega exitosa ni a todos los clientes HTTP. Una respuesta `504` del Gateway puede significar que el Gateway agotó su propio límite antes de observar la respuesta del servicio; para la caída por conexión rechazada de la demostración siguiente, Entregas normalmente termina sus tres envíos antes del límite de 5 s y responde `503`.

## Flujo y recuperación

```mermaid
sequenceDiagram
    autonumber
    actor R as Repartidor
    participant G as api-gateway
    participant E as entregas-service
    database DE as PostgreSQL / esquema entregas
    participant P as pedidos-service
    database DP as PostgreSQL / esquema pedidos

    R->>G: PATCH /paradas/{codParada}/fallo + motivo
    G->>E: Reenvía solicitud autenticada
    E->>DE: Transacción: intención original + outbox PENDING
    DE-->>E: Commit local
    E->>P: PATCH intento-fallido con la clave de la parada
    alt Operación normal
        P->>DP: Transacción: pedido + historial + comando aplicado
        DP-->>P: Commit local
        P-->>E: 200 con estado y contador
        E->>DE: Confirma parada FALLIDA y outbox COMPLETED
        E-->>G: 200
        G-->>R: 200
    else Pedidos caído o timeout
        P--xE: Conexión rechazada / respuesta transitoria
        E->>P: Hasta dos reintentos HTTP configurados
        E->>DE: Vuelve a PENDING, guarda error y próximo intento
        E-->>G: 503 (o 504 si vence el timeout del Gateway)
        G-->>R: Error controlado; la intención local permanece
        Note over E,DE: El scheduler reclama PENDING o PROCESSING con lease vencido
        P->>DP: Al volver: procesa la misma clave y el mismo payload
        DP-->>P: Transacción confirmada o comando idéntico reconocido
        P-->>E: 200, sin doble incremento
        E->>DE: Marca parada FALLIDA y outbox COMPLETED
        Note over DE,DP: Pedido PENDIENTE/DEVUELTO y parada FALLIDA reflejan el mismo intento
    end
```

El estado final del pedido depende de su contador: los fallos uno y dos lo dejan `PENDIENTE`; el tercero lo deja `DEVUELTO`. La parada confirmada queda `FALLIDA` y el comando durable `COMPLETED` en ambos casos.

## Demostración local reproducible

Los comandos de esta sección son para **PowerShell** desde la raíz del repositorio. Se necesitan Docker Compose con motor Linux, Node.js 22 o posterior y un navegador. La planificación consulta OSRM y Open-Meteo, por lo que requiere acceso a esos proveedores y que la validación climática permita la ruta. El token funcional no se crea automáticamente: Keycloak importa realm, clientes y roles, pero hay que crear las cuentas de demo.

### 1. Levantar una instancia limpia

Si ya usaste esta instancia y necesitás volver a empezar con un volumen vacío, `down -v` elimina todos los datos locales de PostgreSQL y Keycloak de este proyecto. Omitílo si querés conservarlos.

```powershell
docker compose down -v
docker compose up --build -d
docker compose ps
```

Esperá a que `postgres`, `keycloak`, `pedidos-service`, `entregas-service` y `api-gateway` aparezcan `healthy`. En PostgreSQL, el bootstrap y las migraciones Flyway ocurren al iniciar los servicios. Cargá después los datos T43:

```powershell
Get-Content -Raw -Encoding utf8 .\infra\postgres\demo-data.sql |
    docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d llegoya_db
```

La carga proporciona depósito `990001`, vehículo `AE123BC` y pedidos `990001` y `990002`. El script es idempotente para esos IDs, pero conserva filas ya existentes; usá el volumen nuevo anterior si necesitás un estado inicial conocido.

### 2. Crear las cuentas funcionales de demo

En `http://127.0.0.1:8083/admin/`, iniciá sesión en el realm `llegoya` con el administrador local (`admin` / `admin_dev`). En **Users**, creá dos usuarios habilitados con contraseñas locales temporales; en **Credentials** establecé una contraseña y en **Role mapping** asigná:

| Usuario sugerido | Único rol funcional necesario |
|---|---|
| `t46-operador` | `OPERADOR_LOGISTICO` |
| `t46-repartidor` | `REPARTIDOR` |

No se requieren roles administrativos ni cuentas de servicio para esas dos cuentas. El flujo OAuth usa Authorization Code con PKCE S256, igual que el cliente `llegoya-web` importado. La función PowerShell siguiente ejecuta un callback temporal en `127.0.0.1:8090`, imprime la URL de login en la consola y devuelve el access token a una variable sin imprimirlo. Ejecutala una vez por cuenta y completá el login indicado en el navegador:

```powershell
function Get-T46AccessToken {
    $nodeCode = @'
import { createHash, randomBytes } from 'node:crypto';
import { createServer } from 'node:http';
import { once } from 'node:events';

const issuer = 'http://127.0.0.1:8083/realms/llegoya';
const redirectUri = 'http://127.0.0.1:8090/callback';
const state = randomBytes(32).toString('base64url');
const verifier = randomBytes(32).toString('base64url');
const challenge = createHash('sha256').update(verifier).digest('base64url');
const server = createServer((request, response) => {
  const callback = new URL(request.url, redirectUri);
  const code = callback.searchParams.get('code');
  const valid = request.method === 'GET' && callback.pathname === '/callback'
    && callback.searchParams.get('state') === state && code;
  response.writeHead(valid ? 200 : 400, {
    'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store'
  });
  response.end(valid ? 'Login recibido; vuelve a la terminal.' : 'Callback inválido.');
  if (valid) server.emit('authorizationCode', code);
});
server.listen(8090, '127.0.0.1');
await once(server, 'listening');
const codePromise = once(server, 'authorizationCode', {
  signal: AbortSignal.timeout(180_000)
}).then(([code]) => code);
const authorization = new URL(issuer + '/protocol/openid-connect/auth');
authorization.search = new URLSearchParams({
  client_id: 'llegoya-web', response_type: 'code', redirect_uri: redirectUri,
  scope: 'openid', prompt: 'login', state, code_challenge: challenge,
  code_challenge_method: 'S256'
}).toString();
process.stderr.write('Abre esta URL e inicia sesión con la cuenta correspondiente:\n'
  + authorization + '\n');
try {
  const code = await codePromise;
  const tokenResponse = await fetch(issuer + '/protocol/openid-connect/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'authorization_code', client_id: 'llegoya-web',
      redirect_uri: redirectUri, code, code_verifier: verifier })
  });
  if (!tokenResponse.ok) throw new Error('Keycloak rechazó el canje PKCE.');
  process.stdout.write((await tokenResponse.json()).access_token);
} finally {
  server.close();
}
'@
    $accessToken = $nodeCode | node --input-type=module
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($accessToken)) {
        throw 'No se pudo obtener el token de Keycloak.'
    }
    return ([string]$accessToken).Trim()
}

$operadorToken = Get-T46AccessToken   # Iniciá sesión como t46-operador
$repartidorToken = Get-T46AccessToken # Iniciá sesión como t46-repartidor
```

### 3. Crear y comenzar una entrega de una parada

Planificá solo el pedido `990001` para que la entrega se pueda cerrar tras resolver esa parada. La respuesta incluye los identificadores reales generados; no asumas un `idEntrega` o `codParada` fijo.

```powershell
$planJson = curl.exe -fsS -X POST http://localhost:8080/entregas `
    -H "Authorization: Bearer $operadorToken" `
    -H 'Content-Type: application/json' `
    --data-raw '{"idDeposito":990001,"codMatricula":"AE123BC","pedidosIds":[990001]}'
if ($LASTEXITCODE -ne 0) { throw 'Falló la planificación; revisá OSRM, Open-Meteo y los logs.' }
$plan = $planJson | ConvertFrom-Json
$idEntrega = $plan.idEntrega
$parada = $plan.paradas[0].codParada
$pedido = $plan.paradas[0].nroPedido

curl.exe -fsS -X PATCH "http://localhost:8080/entregas/$idEntrega/inicio" `
    -H "Authorization: Bearer $repartidorToken"
if ($LASTEXITCODE -ne 0) { throw 'No se pudo iniciar la entrega.' }
```

El cliente de la demo no manda `idOperacion` ni `X-Idempotency-Key` a la API pública de Entregas: la identidad de esta operación es `codParada`. Para el comando interno, Entregas deriva `parada-{codParada}-fallo` y conserva motivo y fecha en la outbox.

### 4. Provocar la caída, registrar el fallo y recuperar

Detené Pedidos sin detener Gateway ni Entregas. La petición siguiente conserva `codParada` y motivo; debe responder `503` en este caso de conexión rechazada. La fila local y su outbox deben sobrevivir.

```powershell
docker compose stop pedidos-service

curl.exe -sS -o NUL -w "HTTP %{http_code}`n" `
    -X PATCH "http://localhost:8080/paradas/$parada/fallo" `
    -H "Authorization: Bearer $repartidorToken" `
    -H 'Content-Type: application/json' `
    --data-raw '{"motivo":"T46: domicilio cerrado durante caída de Pedidos"}'
```

Esperá `HTTP 503`. Si obtuviste `401` o `403`, revisá el token y su rol; si obtuviste `504`, venció el timeout del Gateway y también corresponde revisar la outbox. Reiniciá Pedidos:

```powershell
docker compose start pedidos-service
docker compose ps pedidos-service
```

El scheduler de T35 reclama la operación pendiente cada 15 s por defecto. Este bucle consulta hasta 90 s el estado durable; no crea una segunda operación:

```powershell
for ($i = 0; $i -lt 18; $i++) {
    $estadoOutbox = @"
SELECT estado FROM entregas.intento_fallido_pendiente WHERE cod_parada = $parada;
"@ | docker compose exec -T postgres psql -XAt -U postgres -d llegoya_db
    if ($estadoOutbox.Trim() -eq 'COMPLETED') { break }
    Start-Sleep -Seconds 5
}
if ($estadoOutbox.Trim() -ne 'COMPLETED') {
    throw 'La outbox aún no se completó; revisá la salud de Pedidos y los logs de Entregas.'
}
```

Verificá en las dos tablas de dominio y en el ledger de Pedidos que hay una sola operación aplicada:

```powershell
@"
SELECT p.nro_pedido, ep.nombre AS estado_pedido, p.cant_intentos_fallidos,
       pa.cod_parada, es.nombre AS estado_parada,
       op.estado AS estado_outbox, op.intentos AS envios_outbox,
       op.clave_idempotencia, COUNT(ca.id_comando) AS comandos_pedidos,
       MAX(ca.cant_intentos_resultado) AS contador_en_comando
FROM entregas.parada pa
JOIN entregas.estado es ON es.id_estado = pa.id_estado
JOIN pedidos.pedido p ON p.nro_pedido = pa.nro_pedido
JOIN pedidos.historico_estado_pedido hp
  ON hp.nro_pedido = p.nro_pedido AND hp.fecha_fin IS NULL
JOIN pedidos.estado ep ON ep.id_estado = hp.id_estado
LEFT JOIN entregas.intento_fallido_pendiente op ON op.cod_parada = pa.cod_parada
LEFT JOIN pedidos.comando_aplicado ca
  ON ca.cod_parada = pa.cod_parada AND ca.tipo = 'INTENTO_FALLIDO'
WHERE pa.cod_parada = $parada
GROUP BY p.nro_pedido, ep.nombre, p.cant_intentos_fallidos, pa.cod_parada,
         es.nombre, op.estado, op.intentos, op.clave_idempotencia;
"@ | docker compose exec -T postgres psql -X -U postgres -d llegoya_db
```

Resultado esperado tras el **primer** fallo del pedido: pedido `PENDIENTE`, contador `1`, parada `FALLIDA`, outbox `COMPLETED`, una fila en `comando_aplicado` y clave `parada-{codParada}-fallo`. `envios_outbox` puede superar uno; `comandos_pedidos` debe seguir en uno.

Como comprobación adicional, repetí la misma solicitud pública con el mismo ID de parada y el mismo motivo. Debe devolver `200`; la parada ya está confirmada y el contador y ledger permanecen en `1`. No cambies el motivo para representar un reintento técnico.

```powershell
curl.exe -fsS -X PATCH "http://localhost:8080/paradas/$parada/fallo" `
    -H "Authorization: Bearer $repartidorToken" `
    -H 'Content-Type: application/json' `
    --data-raw '{"motivo":"T46: domicilio cerrado durante caída de Pedidos"}'
```

La operación de caída previa al commit prueba persistencia y recuperación. Para la ventana más ambigua —Pedidos confirmó y se perdió la respuesta— ejecutá además la prueba existente de T35, que simula el commit remoto seguido del timeout y comprueba una sola aplicación del efecto:

```powershell
.\mvnw.cmd -pl entregas-service -am `
    '-Dtest=IntentoFallidoDispatcherT35Test,PedidosClientTest' `
    '-Dsurefire.failIfNoSpecifiedTests=false' test
```

El ciclo de entrega puede cerrarse después de resolver todas sus paradas. El cierre repetido responde `409` por estado ya finalizado y no vuelve a crear historial ni reservas:

```powershell
curl.exe -fsS -X PATCH "http://localhost:8080/entregas/$idEntrega/cierre" `
    -H "Authorization: Bearer $repartidorToken" `
    -H 'Content-Type: application/json' --data-raw '{"requiereMantenimiento":false}'
```

Al terminar, eliminá los tokens de la sesión y apagá los servicios conservando la base con `docker compose down`. Para eliminar también los datos, usá `docker compose down -v` de forma intencional.

## Referencias de implementación

- Planificación y reservas: `entregas-service/src/main/java/backend/llegoya/entregas/service/PlanificacionPersistencia.java`, `PlanificacionValidacionService.java` y migración `V7__reservas_activas_entrega.sql`.
- Intento fallido y outbox: `ParadaFalloTransaccionalService.java`, `IntentoFallidoDispatcher.java`, `IntentoFallidoPendienteStore.java` y migración `V8__outbox_intentos_fallidos.sql`.
- Ledger/idempotencia del pedido: `pedidos-service/src/main/java/backend/llegoya/pedidos/service/PedidoWriter.java` y migración `V4__registrar_comandos_pedido_aplicados.sql`.
- Timeouts Gateway: `api-gateway/src/main/resources/application.yml`. Timeouts y retry del cliente técnico: `llegoya-commons/src/main/java/backend/llegoya/commons/security/TechnicalHttpClient.java` y `entregas-service/src/main/java/backend/llegoya/entregas/pedidos/PedidosClient.java`.
- Contexto y límites ampliados: [Idempotencia y recuperación](IDEMPOTENCIA_Y_RECUPERACION.md), [contratos internos](CONTRATOS_INTERNOS.md), [estados y transiciones](ESTADOS_Y_TRANSICIONES.md) y [demo local](DEMO.md).
