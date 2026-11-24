# LlegoYa — Backend de Logística Urbana

**Trabajo Práctico Integrador · Backend de Aplicaciones 2026**
**Grupo 75 · Comisión 3K2 · UTN FRC**

Sistema de gestión de pedidos y entregas de última milla, implementado como conjunto de microservicios Spring Boot con seguridad JWT, persistencia relacional y comunicación entre servicios autenticada.

---

## Proceso central de negocio

El Operador Logístico registra pedidos y planifica entregas asignando vehículo, depósito y destinatarios. El Repartidor inicia el recorrido en campo y registra el resultado de cada parada (entrega exitosa o fallo con motivo). Si hay fallo, el pedido vuelve a `PENDIENTE` y puede replanificarse; al tercer fallo queda `DEVUELTO`. El cierre de la entrega libera el vehículo. El Cliente final consulta el seguimiento con un token público, sin autenticación.

Consultar el flujo completo de estados en [docs/ESTADOS_Y_TRANSICIONES.md](docs/ESTADOS_Y_TRANSICIONES.md).

---

## Módulos del reactor Maven

| Módulo | Responsabilidad | Puerto local |
|---|---|:---:|
| `llegoya-commons` | Biblioteca JAR compartida: DTOs contractuales, seguridad JWT y políticas de autorización. | — |
| `pedidos-service` | Ciclo de vida de pedidos, historial de estados, seguimiento público y endpoints internos para Entregas. | `8081` |
| `entregas-service` | Flota (depósitos y vehículos), planificación transaccional, integración OSRM/Open-Meteo/Nominatim y resolución de paradas. | `8082` |
| `api-gateway` | Punto de entrada único con enrutamiento explícito y validación JWT vía Keycloak. | `8080` |

**Stack:** Java 25 · Spring Boot 4.1.2 · Spring Cloud 2025.1.4 · Spring Security (OAuth2 Resource Server) · PostgreSQL 17.12 · Flyway · Keycloak 26.8.2 · Docker Compose v2.

---

## Arquitectura

El [diagrama C1 y C2](docs/ARQUITECTURA_C4.md) detalla actores, contenedores, comunicaciones y la topología de red de Compose. En síntesis:

- El API Gateway es el único componente accesible desde el host (puerto `8080`).
- `pedidos-service` y `entregas-service` no publican puertos al host en el Compose raíz; solo se comunican dentro de la red privada `llegoya-net`.
- Keycloak se publica en `127.0.0.1:8083` exclusivamente para administración y pruebas locales.
- PostgreSQL se publica en `127.0.0.1:5433` exclusivamente para inspección local.
- Los microservicios se autentican entre sí con tokens Client Credentials de Keycloak.

---

## Despliegue desde un clon limpio

### Prerrequisitos

| Herramienta | Versión mínima | Verificación |
|---|---|---|
| Docker Desktop (Compose v2) | Compose ≥ 2.0 | `docker compose version` |
| Git | — | `git --version` |
| Puertos libres en el host | `8080`, `8083`, `5433` | — |

No se necesita Java local: los Dockerfiles compilan dentro de contenedores con JDK 25.

### Paso 1 — Clonar y levantar

```bash
git clone https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75.git
cd tp-backend-grupo-75
docker compose up --build -d
```

La primera compilación descarga dependencias de Maven Central e imágenes base; requiere conexión a Internet y puede tardar varios minutos. Los healthchecks garantizan el orden de arranque: PostgreSQL → Keycloak → Pedidos y Entregas → Gateway.

Verificar que todos los servicios estén healthy:

```bash
docker compose ps
```

Todos los contenedores deben mostrar `(healthy)` antes de enviar peticiones al Gateway.

### Paso 2 — Crear los usuarios de prueba en Keycloak

El realm `llegoya` se importa automáticamente con los roles y los clientes técnicos. Los usuarios de prueba **no** están en el import y deben crearse manualmente en la consola de administración:

1. Abrir `http://127.0.0.1:8083/admin/` · Usuario `admin` · Contraseña `admin_dev`.
2. Seleccionar realm **llegoya**.
3. En **Users → Add user**, crear las siguientes cuentas habilitadas y asignar contraseña local temporal en **Credentials**:

   | Usuario | Rol a asignar en **Role mapping** |
   |---|---|
   | `operador-prueba` | `OPERADOR_LOGISTICO` |
   | `repartidor-prueba` | `REPARTIDOR` |

4. Para obtener un token de usuario (Authorization Code con PKCE), usar la [guía de verificación OIDC](infra/keycloak/README.md). Las llamadas de demostración se obtienen con el flujo interactivo documentado en esa guía.

> **Nota T42:** La colección Postman usa el cliente `llegoya-web` con `grant_type=password` (Resource Owner Password Credentials). Ese flujo está deshabilitado en el realm por diseño de seguridad; los usuarios no pueden autenticarse directamente desde Postman sin habilitar Direct Access Grants. Ver [docs/DEFENSA_T47.md § Colección Postman](docs/DEFENSA_T47.md#coleccion-postman) para la alternativa y el estado del issue.

### Paso 3 — Cargar datos de demostración (opcional)

El script crea un depósito, un vehículo disponible y dos pedidos en estado `PENDIENTE`, con coordenadas fijas para que la planificación no dependa de Nominatim. Es idempotente.

```bash
# Bash / Git Bash
cat infra/postgres/demo-data.sql | docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d llegoya_db

# PowerShell
Get-Content -Raw -Encoding utf8 .\infra\postgres\demo-data.sql | docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d llegoya_db
```

Consultar el contenido de los datos y los tokens de seguimiento de los pedidos de demo en [docs/DEMO.md](docs/DEMO.md).

### Paso 4 — Smoke test

Verificar que el Gateway rechaza peticiones sin token:

```bash
curl -i http://localhost:8080/pedidos
# Esperado: HTTP/1.1 401 Unauthorized
```

Consultar un seguimiento público (no requiere autenticación):

```bash
curl http://localhost:8080/seguimiento/747902b7c8f10e94d6cb0412b0412a136e21f70699bc16aaa77f4af80dd16d8e
# Esperado: 200 OK con estado del pedido 990001
```

---

## Rutas del API Gateway

El Gateway publica exclusivamente las rutas de la tabla siguiente. El resto devuelve `404`, incluyendo Swagger UI, OpenAPI, Actuator y los endpoints internos de pedidos.

| Destino | Recurso | Métodos | Paths |
|---|---|---|---|
| Pedidos | Pedidos | `GET` | `/pedidos`, `/pedidos/{id}`, `/pedidos/{id}/historial-estados` |
| Pedidos | Pedidos | `POST` | `/pedidos` |
| Pedidos | Pedidos | `PUT` | `/pedidos/{id}` |
| Pedidos | Pedidos | `PATCH` | `/pedidos/{id}/cancelacion` |
| Pedidos | Seguimiento | `GET` | `/seguimiento/{token}` |
| Entregas | Depósitos | `GET`, `POST`, `PUT`, `PATCH` | `/depositos`, `/depositos/{id}`, `/depositos/{id}/baja` |
| Entregas | Vehículos | `GET`, `POST`, `PUT`, `PATCH` | `/vehiculos`, `/vehiculos/{matricula}`, `/vehiculos/{matricula}/disponibilidad`, `/vehiculos/{matricula}/baja` |
| Entregas | Entregas | `GET`, `POST`, `PATCH` | `/entregas`, `/entregas/{id}`, `/entregas/{id}/ruta`, `/entregas/{id}/paradas`, `/entregas/{id}/inicio`, `/entregas/{id}/cierre` |
| Entregas | Paradas | `GET`, `PATCH` | `/paradas/{id}`, `/paradas/{id}/entrega`, `/paradas/{id}/fallo` |

Variables de entorno del Gateway (definidas en `docker-compose.yml`):

| Variable | Red Compose | Desarrollo local sin Compose |
|---|---|---|
| `PEDIDOS_BASE_URL` | `http://pedidos-service:8081` | `http://127.0.0.1:8081` |
| `ENTREGAS_BASE_URL` | `http://entregas-service:8082` | `http://127.0.0.1:8082` |

Timeout de conexión: 1000 ms. Timeout de respuesta: 5 s. Vencimiento: HTTP `504`.

---

## Seguridad JWT

La autenticación usa OIDC con Keycloak como Identity Provider. El API Gateway valida el JWT en cada petición; los microservicios aplican autorización granular por rol mediante `@PreAuthorize`.

| Rol | Actor | Acceso principal |
|---|---|---|
| `OPERADOR_LOGISTICO` | Humano (funcional) | Gestión de pedidos, depósitos, vehículos y planificación. |
| `REPARTIDOR` | Humano (funcional) | Inicio de recorrido, registro de resultados de paradas y cierre. |
| `INTERNAL_SERVICE` | Cuenta técnica de Keycloak | Endpoints internos S2S: inicio de ruta, entrega y fallo de pedidos. |
| Público | Sin token | Solo `GET /seguimiento/{token}`. |

La matriz completa de endpoints y roles está en [docs/MATRIZ_Y_SEGURIDAD.md](docs/MATRIZ_Y_SEGURIDAD.md). Los contratos S2S entre servicios están en [docs/CONTRATOS_INTERNOS.md](docs/CONTRATOS_INTERNOS.md).

---

## Acceso a Swagger UI y OpenAPI

Swagger UI está disponible directamente en `pedidos-service` y `entregas-service`, **no** a través del Gateway (el Gateway bloquea deliberadamente esas rutas). En Compose, los servicios no publican puertos al host.

**Opción para inspeccionar Swagger localmente (sin Compose):**

```bash
# Compilar y ejecutar cada servicio por separado con una base de datos disponible
./mvnw clean package -pl pedidos-service -am -DskipTests
java -jar pedidos-service/target/pedidos-service-0.0.1-SNAPSHOT.jar

# Swagger UI: http://127.0.0.1:8081/swagger-ui.html
# OpenAPI JSON: http://127.0.0.1:8081/v3/api-docs
```

---

## Colección Postman

La colección [coleccion-api/LlegoYa.postman_collection.json](coleccion-api/LlegoYa.postman_collection.json) cubre el flujo completo: autenticación, alta de recursos, planificación, despacho, resolución de paradas, cierre y escenarios negativos.

> **Requisito previo:** La carpeta `00_Autenticacion` usa `grant_type=password` contra `llegoya-web`. Ese flujo requiere que el cliente tenga habilitado Direct Access Grants en Keycloak. Esta configuración está deshabilitada en el realm por defecto. Ver [docs/DEFENSA_T47.md § Colección Postman](docs/DEFENSA_T47.md#coleccion-postman) para las instrucciones de habilitación temporal o la alternativa con tokens Client Credentials.

---

## Ejecución de pruebas automatizadas

Compilar y ejecutar todas las pruebas del reactor:

```bash
# Windows
.\mvnw.cmd clean verify

# Linux / macOS
./mvnw clean verify
```

La prueba de integración `PlanificacionHttpTest` (entregas) requiere PostgreSQL disponible en `127.0.0.1:5432` con las credenciales de desarrollo. Consultar [infra/postgres/README.md](infra/postgres/README.md).

Ejecutar solo las pruebas de un módulo:

```bash
.\mvnw.cmd -pl pedidos-service -am test
.\mvnw.cmd -pl entregas-service -am test
.\mvnw.cmd -pl api-gateway -am test
```

---

## Operación de la plataforma

```bash
# Estado de contenedores
docker compose ps

# Seguimiento de logs en tiempo real
docker compose logs -f

# Detener sin eliminar volúmenes
docker compose stop

# Detener y eliminar contenedores (conserva volúmenes)
docker compose down

# Detener y eliminar contenedores y volúmenes (entorno limpio)
docker compose down -v
```

Verificar permisos de PostgreSQL:

```bash
docker compose exec postgres sh /opt/llegoya/verify-access.sh
```

---

## Documentación técnica

| Documento | Contenido |
|---|---|
| [docs/ARQUITECTURA_C4.md](docs/ARQUITECTURA_C4.md) | Diagramas C1 y C2 con actores, contenedores y topología de red. |
| [docs/ESTADOS_Y_TRANSICIONES.md](docs/ESTADOS_Y_TRANSICIONES.md) | Máquinas de estado de Pedido, Entrega, Parada y Vehículo. |
| [docs/DER.md](docs/DER.md) | Diagrama entidad-relación y descripción de tablas por servicio. |
| [docs/CONTRATOS_INTERNOS.md](docs/CONTRATOS_INTERNOS.md) | DTOs y contratos de los endpoints S2S entre microservicios. |
| [docs/MATRIZ_Y_SEGURIDAD.md](docs/MATRIZ_Y_SEGURIDAD.md) | Roles, endpoints y autorización por ruta. |
| [docs/IDEMPOTENCIA_Y_RECUPERACION.md](docs/IDEMPOTENCIA_Y_RECUPERACION.md) | Estrategia de idempotencia, consistencia eventual y manejo de fallos. |
| [docs/TRAZABILIDAD_PEDIDOS_T45.md](docs/TRAZABILIDAD_PEDIDOS_T45.md) | Historial de reintentos, contador de fallos y seguimiento público. |
| [docs/api_externas/T44_Documentation.md](docs/api_externas/T44_Documentation.md) | APIs externas (OSRM, Open-Meteo, Nominatim), límites y manejo de errores. |
| [docs/DEMO.md](docs/DEMO.md) | Datos de demostración y tokens de seguimiento precargados. |
| [docs/DEFENSA_T47.md](docs/DEFENSA_T47.md) | Guion de presentación oral y distribución de temas por integrante. |
| [docs/CHECKLIST_ENTREGA_T47.md](docs/CHECKLIST_ENTREGA_T47.md) | Checklist de criterios de la consigna y la rúbrica. |
| [infra/keycloak/README.md](infra/keycloak/README.md) | Configuración de Keycloak local, creación de usuarios y verificación OIDC. |
| [infra/postgres/README.md](infra/postgres/README.md) | Configuración de PostgreSQL, roles y verificación de permisos. |

---

## Contribuir

Consultar la [guía de contribución](CONTRIBUTING.md) para ramas, commits y criterios de terminado.
