# Checklist de Entrega — T47

**Proyecto:** LlegoYa · Grupo 75 · Comisión 3K2  
**Fecha de elaboración:** 24 de noviembre de 2026  
**Base:** Rúbrica General TPI 2026 v0.5, enunciado preliminar y backlog del equipo.

**Leyenda de estado:**

| Símbolo | Significado |
|:---:|---|
| ✅ | Verificado mediante ejecución / inspección del código en `main`. |
| 🔍 | Verificado mediante inspección de código o documentación; no ejecutado en este ciclo. |
| ⏳ | Pendiente de validación; implementado en `main` pero no ejecutado en un entorno integral. |
| 🔒 | Bloqueado por MR pendiente de integración. |

---

## 1. Arquitectura

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| ARQ-01 | Separación funcional en microservicios con responsabilidades bien definidas | ✅ | `pedidos-service` (pedidos y seguimiento) · `entregas-service` (flota y despacho) · `api-gateway` (punto de entrada único) |
| ARQ-02 | Biblioteca compartida (`llegoya-commons`) con tipos y utilidades acordados | ✅ | DTOs contractuales, `ApiPolicy`, `ServletApiSecurity` en `llegoya-commons` |
| ARQ-03 | Diagrama C1 (Contexto) actualizado y coherente con el código | ✅ | [docs/ARQUITECTURA_C4.md](ARQUITECTURA_C4.md) · actores y sistemas externos verificados en `GatewaySecurity`, `PedidosClient`, `OsrmClient`, `OpenMeteoClient` |
| ARQ-04 | Diagrama C2 (Contenedores) con red, puertos y dependencias correctas | ✅ | [docs/ARQUITECTURA_C4.md](ARQUITECTURA_C4.md) · verificado contra `docker-compose.yml` |
| ARQ-05 | DER coherente con las tablas implementadas por Flyway | 🔍 | [docs/DER.md](DER.md) · migraciones V1–V7 (entregas) y V1–V5 (pedidos) |

---

## 2. Proceso de negocio (Funcional)

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| NEG-01 | Creación de pedido con validación del depósito activo en Entregas | ✅ | `PedidoService` · `PedidosClient.consultarDeposito()` · HTTP 422 si inactivo |
| NEG-02 | Seguimiento público del pedido con token aleatorio sin autenticación | ✅ | `GET /seguimiento/{token}` · `permitAll()` en `ApiPolicy` · verificado en `PedidosSecurityTests` |
| NEG-03 | Historial de estados de pedido por transición explícita | ✅ | Tabla `pedidos.historico_estado_pedido` · `PedidoWriter` crea historial en cada transición |
| NEG-04 | Regla RN01: hasta tres intentos fallidos; tercer fallo → `DEVUELTO` | ✅ | `PedidoWriter.registrarIntentoFallido()` · `ParadaFalloTransaccionalService` · `PedidoIntentoFallidoT18HttpTest` |
| NEG-05 | Cancelación de pedido solo en estado `PENDIENTE` | ✅ | `PedidoService.cancelar()` · `ESTADOS_Y_TRANSICIONES.md` |
| NEG-06 | Planificación transaccional: validación, ruta, clima y persistencia | ✅ | `PlanificacionService` → `PlanificacionValidacionService` → `PlanificacionPersistencia` · `PlanificacionHttpTest` |
| NEG-07 | Regla RN02: bloqueo por condiciones climáticas adversas | ✅ | `ConsultorClima` / `ClimaService` · `PlanificacionClimaExtremoApisCaidasTest` · [docs/api_externas/T44_Documentation.md](api_externas/T44_Documentation.md) |
| NEG-08 | Inicio de recorrido distribuido (entrega EN_CURSO, pedidos EN_RUTA) | ✅ | `EntregaEstadoService.iniciar()` · notificaciones S2S a `PedidosClient` · `PlanificacionHttpTest` |
| NEG-09 | Registro de entrega exitosa de parada y actualización de pedido | ✅ | `ParadaEstadoService.registrarEntrega()` · `PedidosClient.notificarEntrega()` |
| NEG-10 | Registro de fallo de parada y reprogramación de pedido | ✅ | `ParadaFalloTransaccionalService` · `PedidosClient.notificarIntentoFallido()` |
| NEG-11 | Cierre de entrega solo con todas las paradas en estado final | ✅ | `EntregaEstadoService.cerrar()` · HTTP 409 si hay paradas en `PENDIENTE` |
| NEG-12 | Liberación de vehículo al cierre: `DISPONIBLE` o `EN_MANTENIMIENTO` | ✅ | `VehiculoService.liberar()` · parámetro `requiereMantenimiento` |
| NEG-13 | Paradas históricas: cada intento genera una nueva fila en `parada` | ✅ | Migración V7 · `ReservaActivaRepository` verifica la asociación por historial vigente |

---

## 3. Seguridad (OIDC / JWT)

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| SEG-01 | Keycloak como Identity Provider con realm importado | ✅ | `infra/keycloak/import/llegoya-realm.json` · `docker-compose.yml` con `--import-realm` |
| SEG-02 | Roles funcionales y técnicos correctamente definidos | ✅ | Realm: `OPERADOR_LOGISTICO`, `REPARTIDOR`, `ADMINISTRADOR`, `INTERNAL_SERVICE` |
| SEG-03 | Gateway valida JWT y retorna 401 en ausencia o token inválido | ✅ | `GatewaySecurity` · `GatewayRoutingTests.gatewayRequiereJwt` |
| SEG-04 | Microservicios aplican autorización granular por rol | ✅ | `@PreAuthorize` en controladores · `ServletApiSecurity` · [docs/MATRIZ_Y_SEGURIDAD.md](MATRIZ_Y_SEGURIDAD.md) |
| SEG-05 | Endpoints internos S2S no publicados en el Gateway | ✅ | Gateway devuelve 404 para `/pedidos/*/inicio-ruta`, `/pedidos/*/entrega`, `/pedidos/*/intento-fallido` · `GatewayRoutingTests` |
| SEG-06 | Clientes técnicos con Client Credentials, sin roles funcionales | ✅ | `llegoya-interno` y `llegoya-pedidos` · cuentas de servicio con solo `INTERNAL_SERVICE` |
| SEG-07 | Seguimiento público sin autenticación | ✅ | `GET /seguimiento/{token}` · `permitAll()` |
| SEG-08 | Usuarios de prueba con roles correctos | ⏳ | Deben crearse manualmente en Keycloak local; no están en el import. Ver [infra/keycloak/README.md](../infra/keycloak/README.md) |

---

## 4. Persistencia y migraciones

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| PER-01 | Base de datos PostgreSQL 17 con imagen fijada por digest | ✅ | `docker-compose.yml` · `postgres:17.12-bookworm@sha256:...` |
| PER-02 | Esquemas separados `pedidos` y `entregas` con roles de mínimos privilegios | ✅ | `infra/postgres/bootstrap.sql` · roles `*_app` y `*_migrator` por servicio |
| PER-03 | Migraciones Flyway completas y aplicables en orden | ✅ | V1–V7 en `entregas-service` · V1–V5 en `pedidos-service` |
| PER-04 | Idempotencia de comandos: tabla `comando_aplicado` en Pedidos | ✅ | Migración V4 de pedidos · `PedidoWriter.registrarComando()` |
| PER-05 | Reservas activas con control de concurrencia optimista (V7) | ✅ | `V7__reservas_activas_entrega.sql` · `ReservaActivaRepository` · `PlanificacionPersistencia` |

---

## 5. Integración entre microservicios

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| INT-01 | Comunicación S2S autenticada con tokens Client Credentials | ✅ | `PedidosClient` en `entregas-service` · `OAuth2AuthorizedClientManager` · `CONTRATOS_INTERNOS.md` |
| INT-02 | Idempotencia en comandos S2S con clave `X-Idempotency-Key` | ✅ | Claves `parada-{cod}-inicio-ruta`, `parada-{cod}-entrega`, `parada-{cod}-fallo` · `PedidoWriter` |
| INT-03 | Reintentos inmediatos con backoff ante fallo de Pedidos | ✅ | `NotificadorIntentoFallidoPedidos` · `PedidosCircuitBreakerConfiguration` |
| INT-04 | Consulta de depósito desde Pedidos a Entregas validada | ✅ | `PedidosClient.consultarDeposito()` · `PedidoService` |
| INT-05 | Consulta por lote `GET /pedidos?ids=...` exclusivamente interna | ✅ | Gateway rechaza con 404 si se incluye el parámetro `ids` externamente · [docs/CONTRATOS_INTERNOS.md](CONTRATOS_INTERNOS.md) |

---

## 6. Integración con APIs externas

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| EXT-01 | OSRM: orden óptimo de visita y cálculo de distancia/duración | ✅ | `OsrmClient` · endpoint `/trip/v1/driving/` · configurable vía `OSRM_BASE_URL` |
| EXT-02 | Open-Meteo: pronóstico horario con verificación de RN02 | ✅ | `OpenMeteoClient` / `ClimaService` · umbrales documentados en [docs/api_externas/T44_Documentation.md](api_externas/T44_Documentation.md) |
| EXT-03 | Nominatim: geocodificación opcional (deshabilitado por defecto) | ✅ | `NominatimClient` · `NOMINATIM_ENABLED=false` · URL de host público rechazada explícitamente |
| EXT-04 | Resiliencia ante APIs caídas: timeouts configurables y manejo de error | ✅ | Timeouts en `docker-compose.yml` · `PlanificacionClimaExtremoApisCaidasTest` |

---

## 7. Infraestructura y despliegue

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| INF-01 | `docker compose up --build` desde clon limpio levanta toda la plataforma | ⏳ | Verificado conceptualmente (Compose y Dockerfiles en `main`); pendiente de prueba en entorno limpio certificada. |
| INF-02 | Healthchecks HTTP encadenados entre contenedores | ✅ | `docker-compose.yml`: PostgreSQL → Keycloak → Pedidos/Entregas → Gateway |
| INF-03 | Pedidos y Entregas no publican puertos al host en Compose integral | ✅ | `docker-compose.yml` · solo Gateway (8080), Keycloak (127.0.0.1:8083) y PG (127.0.0.1:5433) expuestos |
| INF-04 | Variables de entorno sin secretos hardcodeados en imágenes | ✅ | Secretos en variables de entorno de Compose · `.env.example` sin valores reales de producción |
| INF-05 | `.env.example` completo y documentado | ✅ | Incluye todas las variables de Compose con valores de ejemplo de desarrollo |

---

## 8. Documentación de API (Swagger / OpenAPI)

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| DOC-01 | SpringDoc / OpenAPI configurado en `pedidos-service` y `entregas-service` | ✅ | `OpenApiConfiguration` en ambos servicios · springdoc-openapi 3.2.0 |
| DOC-02 | Respuestas de error estándar anotadas con `@ApiResponse` | ✅ | `StandardApiErrors` en ambos servicios · clases de controladores con `@Operation` |
| DOC-03 | Acceso a Swagger UI documentado (con restricción de red en Compose) | ✅ | Sección en [README.md](../README.md#acceso-a-swagger-ui-y-openapi) |

---

## 9. Pruebas automatizadas

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| TEST-01 | Tests de seguridad del Gateway (`GatewayRoutingTests`, `ApiGatewayApplicationTests`) | ✅ | Verificado en código en `main` · pasan con `mvnw -pl api-gateway -am test` |
| TEST-02 | Tests unitarios de pedidos: transiciones, cancelación, historial, seguimiento | ✅ | `PedidoServiceTest`, `PedidoWriterT18Test`, `PedidoServiceT38Test` |
| TEST-03 | Tests de integración HTTP de pedidos: fallo, persistencia, seguridad | ✅ | `PedidoIntentoFallidoT18HttpTest`, `PedidoIntentoFallidoT18PersistenceTest`, `PedidosSecurityTests` |
| TEST-04 | Tests de repositorios y servicios de entregas | ✅ | `EntregasRepositoryTests`, `EntregaEstadoServiceTest`, `ParadaEstadoServiceTest`, `VehiculoServiceTest` |
| TEST-05 | Tests de reglas de concurrencia y fallo transaccional | ✅ | `ParadaFalloTransaccionalServiceTest`, `ParadaReprogramacionWorkflowTest` |
| TEST-06 | Tests de clima extremo y APIs externas caídas | ✅ | `PlanificacionClimaExtremoApisCaidasTest` · [docs/TESTS_CLIMA_APIS_T40.md](TESTS_CLIMA_APIS_T40.md) |
| TEST-07 | Tests de integración HTTP de planificación (requiere PostgreSQL) | ✅ | `PlanificacionHttpTest` · requiere `127.0.0.1:5432` disponible |
| TEST-08 | Tests de integración E2E (flujo completo con servidor simulado de Keycloak) | 🔒 | Pendiente de merge de `origin/t41` (`EntregaFlujoCompletoT41HttpTest`, `PedidoFlujoCompletoT41HttpTest`) |

---

## 10. Colección Postman

| # | Criterio | Estado | Evidencia / Referencia |
|---|---|:---:|---|
| POST-01 | Colección con flujo completo en `coleccion-api/` | ✅ | `LlegoYa.postman_collection.json` · 7 carpetas (00–06) + 90 negativos |
| POST-02 | Variables encadenadas sin credenciales reales | ✅ | `local.postman_environment.json` · contraseñas vacías en el archivo |
| POST-03 | Ejecución automatizada de la colección sin intervención manual | 🔒 | Bloqueado por incompatibilidad de flujo de autenticación (ver [docs/DEFENSA_T47.md § Colección Postman](DEFENSA_T47.md#coleccion-postman)) |
| POST-04 | Escenarios negativos de seguridad (401, 403, capacidad, fallo) | ✅ | Carpeta `90_Escenarios_negativos` con 20 peticiones |

---

## 11. Documentación técnica existente

| Documento | Estado | Notas |
|---|:---:|---|
| [docs/ARQUITECTURA_C4.md](ARQUITECTURA_C4.md) | ✅ | C1 y C2 coherentes con código actual y Compose. |
| [docs/ESTADOS_Y_TRANSICIONES.md](ESTADOS_Y_TRANSICIONES.md) | ✅ | Máquinas de estado alineadas con servicios actuales. |
| [docs/DER.md](DER.md) | ✅ | Tablas alineadas con migraciones V1–V7 (entregas) y V1–V5 (pedidos). |
| [docs/CONTRATOS_INTERNOS.md](CONTRATOS_INTERNOS.md) | ✅ | DTOs y contratos S2S actualizados (T45). |
| [docs/MATRIZ_Y_SEGURIDAD.md](MATRIZ_Y_SEGURIDAD.md) | ✅ | Roles y autorización por endpoint verificados contra código. |
| [docs/IDEMPOTENCIA_Y_RECUPERACION.md](IDEMPOTENCIA_Y_RECUPERACION.md) | ✅ | Estrategia documentada coherente con `main`. |
| [docs/TRAZABILIDAD_PEDIDOS_T45.md](TRAZABILIDAD_PEDIDOS_T45.md) | ✅ | Historial, contador de fallos y seguimiento. |
| [docs/api_externas/T44_Documentation.md](api_externas/T44_Documentation.md) | ✅ | APIs externas, límites, privacidad y secuencia de planificación. |
| [docs/DEMO.md](DEMO.md) | ✅ | Datos y tokens de demo reproducibles. |
| [docs/DEFENSA_T47.md](DEFENSA_T47.md) | ✅ | Guion de defensa y distribución de temas. *(creado en T47)* |
| [docs/CHECKLIST_ENTREGA_T47.md](CHECKLIST_ENTREGA_T47.md) | ✅ | Este documento. *(creado en T47)* |
| `T46_defensa_consistencia.md` | 🔒 | Pendiente de merge de `origin/feature/t46_defensa_consistencia`. La ubicación final (carpeta `docs/`) debe coordinarse con el responsable. |

---

## 12. Criterios de reproducibilidad (T47)

| # | Criterio | Estado | Notas |
|---|---|:---:|---|
| T47-01 | README explica instalación desde clon limpio sin pasos ocultos | ✅ | [README.md](../README.md) · pasos 1–4 verificados contra código y Compose |
| T47-02 | Versiones de tecnologías verificadas y correctas | ✅ | Java 25 (`pom.xml` y `java -version` local) · Spring Boot 4.1.2 · Keycloak 26.8.2 · PostgreSQL 17.12 |
| T47-03 | Puertos documentados y consistentes con Compose | ✅ | Gateway 8080 (externo) · Keycloak 127.0.0.1:8083 · PG 127.0.0.1:5433 · Pedidos 8081 y Entregas 8082 (internos) |
| T47-04 | Guion de demostración ejecutable por cualquier integrante | ✅ | [docs/DEFENSA_T47.md](DEFENSA_T47.md) |
| T47-05 | Checklist de entrega completo y actualizado | ✅ | Este documento |
| T47-06 | Distribución de temas por integrante documentada | ✅ | [docs/DEFENSA_T47.md § Distribución](DEFENSA_T47.md#distribución-sugerida-de-temas-5-integrantes) |

---

## Dependencias pendientes que pueden afectar la calificación

| Dependencia | Rama | Riesgo si no se integra antes de la entrega |
|---|---|---|
| Tests E2E (T41) | `origin/t41` | Criterio TEST-08 sin cumplir · menor impacto si se muestra en Postman |
| Defensa de consistencia (T46) | `origin/feature/t46_defensa_consistencia` | Documento de apoyo para preguntas del tribunal sobre idempotencia; sin él el guion de DEFENSA_T47.md cubre el tema |
| Ejecución automatizada de Postman (T42 fix) | Pendiente en T42 | Si no se resuelve el issue de autenticación, POST-03 permanece bloqueado |
