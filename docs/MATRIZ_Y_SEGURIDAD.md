# Matriz de Seguridad, Roles y Autorización — LlegoYa

Este documento define los roles configurados en Keycloak, las reglas de autorización por endpoint sobre `api-gateway` (`:8080`), `pedidos-service` (`:8081`) y `entregas-service` (`:8082`), la protección de rutas internas y los casos de prueba (`2xx`, `401`, `403`).

---

## 1. Arquitectura de Seguridad (OIDC / JWT)

1. **Keycloak (Identity Provider):** Emite tokens JWT firmados con los roles asignados al usuario o cliente técnico.
2. **API Gateway (`api-gateway` — Puerto `8080`):**
   - Único punto de entrada externo (`spring-cloud-starter-gateway-server-webflux`).
   - Valida firma, vigencia (`exp`) y emisor (`iss`) del JWT contra Keycloak.
   - Retorna **`401 Unauthorized`** ante solicitudes a rutas protegidas sin token o con token inválido/expirado.
   - Bloquea llamadas externas directas hacia los endpoints de transición interna de pedidos (`/pedidos/*/inicio-ruta`, `/pedidos/*/entrega`, `/pedidos/*/intento-fallido`).
3. **Microservicios (`pedidos-service` y `entregas-service`):**
   - Validan el token JWT y aplican autorización granular por rol mediante `@PreAuthorize` utilizando el conversor de autoridades compartido en `llegoya-commons`.

---

## 2. Roles en Keycloak

| Rol | Descripción | Alcance |
| :--- | :--- | :--- |
| **`OPERADOR_LOGISTICO`** | Gestiona pedidos, depósitos, vehículos y planificación de entregas. | Endpoints administrativos y de planificación en `pedidos-service` y `entregas-service`. |
| **`REPARTIDOR`** | Registra en campo el inicio y los resultados de las entregas. | Consulta de entregas/ruta/paradas, inicio, resolución de paradas y cierre. El modelo actual no vincula una entrega a un repartidor individual. |
| **`ADMINISTRADOR`** | Administra usuarios y asignación de roles en Keycloak. | Gestión de identidades y accesos en Keycloak. |
| **`INTERNAL_SERVICE`** | Cuenta técnica (*Client Credentials* de Keycloak) utilizada por los microservicios. | Invocación de endpoints internos entre `entregas-service` y `pedidos-service`. |

---

## 3. Matriz de Autorización por Endpoint

### 3.1. `pedidos-service` (`:8081`)

| Recurso | Método | Endpoint | Roles permitidos | Respuesta sin permiso |
| :--- | :--- | :--- | :--- | :--- |
| Pedidos | `POST` | `/pedidos` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Pedidos | `GET` | `/pedidos` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Pedidos | `GET` | `/pedidos/{id}` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | `401` sin token / `403` `REPARTIDOR` |
| Pedidos | `PUT` | `/pedidos/{id}` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Pedidos | `PATCH` | `/pedidos/{id}/cancelacion` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Historial | `GET` | `/pedidos/{id}/historial-estados` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Pedidos *(Interno)* | `PATCH` | `/pedidos/{id}/inicio-ruta` | `INTERNAL_SERVICE` | `403` desde clientes externos |
| Pedidos *(Interno)* | `PATCH` | `/pedidos/{id}/entrega` | `INTERNAL_SERVICE` | `403` desde clientes externos |
| Pedidos *(Interno)* | `PATCH` | `/pedidos/{id}/intento-fallido` | `INTERNAL_SERVICE` | `403` desde clientes externos |
| Seguimiento | `GET` | `/seguimiento/{token}` | **Público (`permitAll`)** | `404` si el token no existe |

### 3.2. `entregas-service` (`:8082`)

| Recurso | Método | Endpoint | Roles permitidos | Respuesta sin permiso |
| :--- | :--- | :--- | :--- | :--- |
| Depósitos | `POST` | `/depositos` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Depósitos | `GET` | `/depositos` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Depósitos | `GET` | `/depositos/{idDeposito}` | `OPERADOR_LOGISTICO`, `INTERNAL_SERVICE` | `401` sin token / `403` `REPARTIDOR` |
| Depósitos | `PUT` | `/depositos/{idDeposito}` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Depósitos | `PATCH` | `/depositos/{idDeposito}/baja` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Vehículos | `POST` | `/vehiculos` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Vehículos | `GET` | `/vehiculos` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Vehículos | `GET` | `/vehiculos/{matricula}` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Vehículos | `PUT` | `/vehiculos/{matricula}` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Vehículos | `PATCH` | `/vehiculos/{matricula}/disponibilidad` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Vehículos | `PATCH` | `/vehiculos/{matricula}/baja` | `OPERADOR_LOGISTICO` | `401` sin token / `403` otro rol |
| Entregas | `POST` | `/entregas` | `OPERADOR_LOGISTICO` | `401` sin token / `403` `REPARTIDOR` |
| Entregas | `GET` | `/entregas` | `OPERADOR_LOGISTICO` | `401` sin token / `403` `REPARTIDOR` |
| Entregas | `GET` | `/entregas/{id}` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Ruta | `GET` | `/entregas/{id}/ruta` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Entregas | `PATCH` | `/entregas/{id}/inicio` | `REPARTIDOR` | `401` sin token / `403` `OPERADOR_LOGISTICO` |
| Paradas | `GET` | `/entregas/{id}/paradas` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Paradas | `GET` | `/paradas/{id}` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Paradas | `GET` | `/paradas` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Paradas | `PATCH` | `/paradas/{id}/entrega` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Paradas | `PATCH` | `/paradas/{id}/fallo` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |
| Entregas | `PATCH` | `/entregas/{id}/cierre` | `OPERADOR_LOGISTICO`, `REPARTIDOR` | `401` sin token / `403` sin rol válido |

---

## 4. Protección de Endpoints Internos

1. **Filtro en `api-gateway`:** No se exponen rutas públicas hacia `/pedidos/*/inicio-ruta`, `/pedidos/*/entrega` ni `/pedidos/*/intento-fallido`.
2. **Autenticación servicio-a-servicio:** `entregas-service` y `pedidos-service` se autentican mediante el flujo `client_credentials` de Keycloak obteniendo un token con rol `INTERNAL_SERVICE`.
3. **Verificación en controlador:** Los endpoints internos exigen `@PreAuthorize("hasRole('INTERNAL_SERVICE')")`.

---

## 5. Casos de Verificación de Seguridad

| ID | Escenario | Solicitud | Resultado Esperado |
| :--- | :--- | :--- | :--- |
| **SEC-01 (N01)** | Acceso sin token | `GET /pedidos` sin `Authorization` | `401 Unauthorized` |
| **SEC-02 (N02)** | Rol insuficiente en pedidos | `POST /pedidos` con JWT de `REPARTIDOR` | `403 Forbidden` |
| **SEC-03 (N02)** | Rol insuficiente en entregas | `POST /entregas` con JWT de `REPARTIDOR` | `403 Forbidden` |
| **SEC-04** | Rol no permitido en resolución de parada | `PATCH /paradas/501/fallo` con JWT de `ADMINISTRADOR` | `403 Forbidden` |
| **SEC-05** | Acceso directo a endpoint interno | `PATCH /pedidos/101/entrega` con JWT de `REPARTIDOR` | `403 Forbidden` |
| **SEC-06 (P07)** | Acceso autorizado por rol | `POST /pedidos` con JWT de `OPERADOR_LOGISTICO` | `201 Created` |
| **SEC-07 (P06)** | Seguimiento público | `GET /seguimiento/{tokenValido}` sin `Authorization` | `200 OK` |
| **SEC-08 (T31/T32)** | Resolución de parada autorizada | `PATCH /paradas/501/fallo` con JWT de `OPERADOR_LOGISTICO` o `REPARTIDOR` | `200 OK` |
