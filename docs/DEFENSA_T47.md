# Guion de Presentación y Defensa — T47

**Proyecto:** LlegoYa · Grupo 75 · Comisión 3K2  
**Propósito:** Preparar al equipo para la defensa oral, la demostración funcional en vivo y las preguntas técnicas del tribunal.

---

## Distribución sugerida de temas (5 integrantes)

Cada integrante lidera la explicación de su bloque. Todos deben poder responder preguntas cruzadas.

| Integrante | Bloque | Temas principales |
|:---:|---|---|
| **1** | Arquitectura y Gateway | Diagrama C1/C2, decisión de microservicios, rutas del Gateway, validación JWT en el borde, exclusión de rutas internas. |
| **2** | Seguridad y Keycloak | Roles, flujos OIDC (Authorization Code con PKCE para humanos; Client Credentials para cuentas técnicas), `llegoya-web` vs `llegoya-interno` y `llegoya-pedidos`, política de red privada. |
| **3** | Proceso de negocio — Pedidos | Ciclo de vida del pedido, historial de estados, seguimiento público con token, cancelación, regla de tres fallos (RN01) y política de modificación solo en `PENDIENTE`. |
| **4** | Proceso de negocio — Entregas | Planificación transaccional, integración OSRM y Open-Meteo, reglas climáticas (RN02), concurrencia con reservas activas (doble asignación), inicio de recorrido S2S, resolución de paradas y cierre. |
| **5** | Infraestructura y operabilidad | Estructura Maven reactor, Flyway y esquemas separados en PostgreSQL, Docker Compose (healthchecks, red privada), idempotencia y recuperación distribuida, pruebas automatizadas. |

---

## Presentación inicial (≈ 5 minutos)

Sugerencia de orden:

1. **Contexto del problema:** Coordinar entregas de última milla desde múltiples depósitos con restricciones de capacidad, clima y reintentos.
2. **Decisión de arquitectura:** Por qué microservicios; responsabilidades de `pedidos-service` y `entregas-service`; qué queda en `llegoya-commons`.
3. **Topología en producción local:** Un diagram C2 en pantalla; señalar puertos, red privada y Gateway.
4. **Proceso de entrega de punta a punta:** Recorrer brevemente el flujo desde `POST /pedidos` hasta seguimiento del destinatario.

---

## Demostración funcional (≈ 10–15 minutos)

La demostración puede seguir dos caminos equivalentes: Postman/colección o `curl` manual. Ambos se describen aquí.

### A. Preparación del entorno (antes de comenzar)

```bash
# 1. Plataforma completa en ejecución
docker compose ps
# Todos los servicios: (healthy)

# 2. Datos de demo cargados (ver docs/DEMO.md)
# 3. Usuarios operador-prueba y repartidor-prueba creados en Keycloak
#    Consultar infra/keycloak/README.md
```

### B. Autenticación — Obtener tokens

Los tokens se obtienen mediante el flujo de Authorization Code con PKCE desde el cliente `llegoya-web`.  
El script `infra/keycloak/verify-oidc.mjs` automatiza el flujo interactivo:

```powershell
node verify-oidc.mjs user OPERADOR_LOGISTICO
# Abrir el enlace, autenticarse como operador-prueba; el script muestra el token válido.

node verify-oidc.mjs user REPARTIDOR
# Autenticarse como repartidor-prueba.
```

> Los tokens técnicos entre microservicios (Client Credentials) los obtienen los propios servicios de forma automática.

### C. Seguimiento público (sin autenticación)

Muestra que el sistema expone un único endpoint público, accesible por el Destinatario sin credenciales:

```bash
curl -s http://localhost:8080/seguimiento/747902b7c8f10e94d6cb0412b0412a136e21f70699bc16aaa77f4af80dd16d8e | python -m json.tool
# Esperado: 200 OK · pedido 990001 · estado PENDIENTE (con datos de demo cargados)
```

### D. Gestión de recursos (Operador Logístico)

```bash
export TOKEN_OPERADOR="<token obtenido en paso B>"

# Listar pedidos de demo
curl -s -H "Authorization: Bearer $TOKEN_OPERADOR" http://localhost:8080/pedidos | python -m json.tool

# Consultar un pedido
curl -s -H "Authorization: Bearer $TOKEN_OPERADOR" http://localhost:8080/pedidos/990001 | python -m json.tool

# Listar vehículos disponibles
curl -s -H "Authorization: Bearer $TOKEN_OPERADOR" http://localhost:8080/vehiculos | python -m json.tool
```

### E. Planificación de entrega

```bash
# Planificar los pedidos 990001 y 990002 con el vehículo AE123BC
curl -s -X POST http://localhost:8080/entregas \
  -H "Authorization: Bearer $TOKEN_OPERADOR" \
  -H "Content-Type: application/json" \
  -d '{"idDeposito": 990001, "codMatricula": "AE123BC", "pedidosIds": [990001, 990002]}' | python -m json.tool
# Esperado: 201 Created con el id de la entrega y las paradas ordenadas por ruta (OSRM)

export ENTREGA_ID="<id de la entrega creada>"
```

Punto de discusión para el tribunal: la planificación llama a OSRM para ordenar destinos y a Open-Meteo para verificar clima antes de persistir. Si el clima supera los umbrales de RN02, devuelve 422. La persistencia es transaccional: entrega, paradas, historial y reservas en una sola transacción con bloqueo de vehículo.

### F. Inicio de recorrido (Repartidor)

```bash
export TOKEN_REPARTIDOR="<token de repartidor>"

curl -s -X PATCH http://localhost:8080/entregas/$ENTREGA_ID/inicio \
  -H "Authorization: Bearer $TOKEN_REPARTIDOR" | python -m json.tool
# Esperado: 200 OK · entrega EN_CURSO · pedidos EN_RUTA (coordinación S2S con Pedidos)
```

### G. Registro de resultados de paradas

```bash
# Listar paradas para obtener sus IDs
curl -s -H "Authorization: Bearer $TOKEN_REPARTIDOR" http://localhost:8080/entregas/$ENTREGA_ID/paradas | python -m json.tool

export PARADA1="<id parada 1>"
export PARADA2="<id parada 2>"

# Entrega exitosa de la primera parada
curl -s -X PATCH http://localhost:8080/paradas/$PARADA1/entrega \
  -H "Authorization: Bearer $TOKEN_REPARTIDOR" | python -m json.tool
# Esperado: 200 OK · parada ENTREGADA · pedido 990001 ENTREGADO

# Fallo en la segunda parada
curl -s -X PATCH http://localhost:8080/paradas/$PARADA2/fallo \
  -H "Authorization: Bearer $TOKEN_REPARTIDOR" \
  -H "Content-Type: application/json" \
  -d '{"motivo": "Ausente en domicilio"}' | python -m json.tool
# Esperado: 200 OK · parada FALLIDA · pedido 990002 vuelve a PENDIENTE (1er fallo)
```

Punto de discusión: `ParadaFalloTransaccionalService` persiste la intención de fallo antes de notificar a Pedidos. Pedidos registra el comando en `comando_aplicado` con la clave idempotente `parada-{cod}-fallo`. Un reintento con la misma clave no duplica el contador.

### H. Cierre de entrega y liberación de vehículo

```bash
# Cerrar con todas las paradas en estado final
curl -s -X PATCH http://localhost:8080/entregas/$ENTREGA_ID/cierre \
  -H "Authorization: Bearer $TOKEN_OPERADOR" \
  -H "Content-Type: application/json" \
  -d '{"requiereMantenimiento": false}' | python -m json.tool
# Esperado: 200 OK · entrega FINALIZADO · vehículo AE123BC → DISPONIBLE

# Verificar que el pedido fallido se puede replanificar
curl -s -H "Authorization: Bearer $TOKEN_OPERADOR" http://localhost:8080/pedidos/990002 | python -m json.tool
# Esperado: estado PENDIENTE, cantIntentosFallidos: 1
```

### I. Escenarios negativos a mostrar

| Escenario | Acción | Respuesta esperada |
|---|---|---|
| Sin token | `GET /pedidos` sin `Authorization` | `401 Unauthorized` |
| Rol incorrecto | Repartidor intenta `POST /pedidos` | `403 Forbidden` |
| Ruta interna no publicada | `PATCH /pedidos/990001/inicio-ruta` vía Gateway | `404` (Gateway no expone esa ruta) |
| Capacidad excedida | Planificar pedidos que superan peso/volumen del vehículo | `422 Unprocessable Entity` |
| Cierre con paradas pendientes | `PATCH /entregas/{id}/cierre` con paradas aún en `PENDIENTE` | `409 Conflict` |
| Tercer fallo | Tres intentos fallidos sobre un mismo pedido | Estado `DEVUELTO` (terminal) |

---

## Colección Postman {#coleccion-postman}

La colección `coleccion-api/LlegoYa.postman_collection.json` cubre todos los escenarios anteriores con variables encadenadas. Incluye 7 carpetas (00–06 y 90 de negativos).

**Issue conocido:** La carpeta `00_Autenticacion` usa `grant_type=password` contra el cliente `llegoya-web`. El realm importado tiene Direct Access Grants deshabilitado en ese cliente (decisión de seguridad de T12). Para ejecutar la colección automatizada se requiere una de las siguientes alternativas:

1. **Habilitar temporalmente Direct Access Grants** en `llegoya-web` desde la consola de Keycloak local (`http://127.0.0.1:8083/admin/`), ejecutar la colección y revertir. Esta habilitación no persiste fuera del entorno local y no implica modificar el realm importado en repositorio. Es una operación del entorno de prueba local, no una modificación de seguridad de la entrega.

2. **Usar `llegoya-interno` con Client Credentials** para obtener un token `INTERNAL_SERVICE` y sustituir manualmente el valor de `tokenOperador` en el entorno de Postman. Esta alternativa es funcional pero no recorre el flujo de roles funcionales humanos.

La responsabilidad de decidir e implementar la solución definitiva corresponde a quien complete el MR de T42. El issue está identificado en [README.md § Colección Postman](../README.md#colección-postman).

---

## Preguntas técnicas frecuentes y respuestas de referencia

### ¿Por qué un único API Gateway y no cada servicio expuesto directamente?

El Gateway centraliza la validación JWT y el enrutamiento. Los microservicios confían en que el token ya fue validado y solo aplican autorización granular por rol. Las rutas internas (inicio de ruta, entrega, fallo de pedido) no se publican en el Gateway; solo son accesibles por `entregas-service` dentro de la red privada.

### ¿Qué ocurre si Pedidos cae durante el inicio de recorrido?

`PATCH /entregas/{id}/inicio` envía comandos de inicio por parada. Si alguno falla, la entrega permanece en `PLANIFICADO` y el vehículo en `DISPONIBLE`. Repetir el endpoint reenvía los comandos con las mismas claves idempotentes; Pedidos reconoce los ya aplicados sin duplicar. Consultar el flujo completo en [docs/IDEMPOTENCIA_Y_RECUPERACION.md](IDEMPOTENCIA_Y_RECUPERACION.md).

### ¿Cómo evita el sistema la doble asignación de pedido o vehículo?

La migración V7 de Entregas crea una tabla de reservas activas. La transacción de planificación bloquea la fila del vehículo, verifica su disponibilidad y registra las reservas con `ON CONFLICT ON CONSTRAINT`. Una colisión revierte la transacción completa y devuelve HTTP 409. Consultar [docs/IDEMPOTENCIA_Y_RECUPERACION.md § Concurrencia y reservas](IDEMPOTENCIA_Y_RECUPERACION.md#concurrencia-y-reservas).

### ¿Cómo se valida el clima?

`entregas-service` consulta Open-Meteo para el pronóstico horario en la zona del depósito y cada destino. Si alguna variable supera los umbrales de RN02 (precipitación, ráfagas de viento, visibilidad, código WMO de tormenta severa), la planificación devuelve 422. Las pruebas de esta lógica están en `PlanificacionClimaExtremoApisCaidasTest` y `PlanificacionHttpTest`. Ver [docs/api_externas/T44_Documentation.md](api_externas/T44_Documentation.md).

### ¿Cómo funciona la idempotencia en el intento fallido?

Entregas persiste el motivo y la fecha en la fila de `parada` antes de notificar a Pedidos. Pedidos registra el comando en `pedidos.comando_aplicado` con una clave `parada-{cod}-fallo`. Un reintento con la misma clave y mismo payload devuelve el estado/contador vigente sin incrementar. Una clave incompatible (mismo cod, payload distinto) devuelve 409.

### ¿Por qué Nominatim está deshabilitado por defecto?

La instancia pública de Nominatim (`nominatim.openstreetmap.org`) prohíbe enviar datos de producción y requiere un `User-Agent` identificado. `entregas-service` rechaza explícitamente esa URL. Para habilitarlo debe configurarse una instancia propia con `NOMINATIM_ENABLED=true` y `NOMINATIM_BASE_URL`. Los datos de demo incluyen coordenadas para evitar esta dependencia.

### ¿Cómo se autentican los microservicios entre sí?

`pedidos-service` y `entregas-service` usan los clientes confidenciales `llegoya-pedidos` y `llegoya-interno` con Client Credentials. El token obtenido porta el rol `INTERNAL_SERVICE` y se envía como `Bearer` en cada llamada S2S. Las cuentas de servicio no tienen roles funcionales (`OPERADOR_LOGISTICO`, `REPARTIDOR`).

---

## Aspectos aún pendientes de integrar (MRs en curso)

> Estas secciones se completarán tras integrar los MRs correspondientes. No documentar como implementadas hasta confirmar la integración en `main`.

| Item | MR / Rama | Qué agrega |
|---|---|---|
| Tests E2E integración | `origin/t41` | `EntregaFlujoCompletoT41HttpTest` y `PedidoFlujoCompletoT41HttpTest`: flujo completo con servidor simulado de Keycloak y base real. |
| Defensa de consistencia distribuida | `origin/feature/t46_defensa_consistencia` | Documento específico de idempotencia, reintentos y demostración de fallo controlado. |
