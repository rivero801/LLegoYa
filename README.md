# LlegoYa - Backend de Aplicaciones 2026 (Grupo 75)

Este repositorio aloja el desarrollo del backend de LlegoYa, un sistema de logística y entregas para el Trabajo Práctico Integrador de Backend de Aplicaciones.

El objetivo del sistema es ayudar a una organización a coordinar entregas desde diferentes puntos de distribución hacia destinatarios en una región específica, gestionando capacidades de vehículos y restricciones de pedidos.



## Arquitectura actual

El reactor Maven contiene tres aplicaciones HTTP y una biblioteca de compilación. El Gateway enruta las operaciones externas y valida JWT; Pedidos y Entregas aplican su propia seguridad y administran sus respectivos dominios. El despliegue local integra Keycloak y un PostgreSQL compartido por los dos servicios.

- **`pedidos-service`** gestiona altas, edición, cancelación, consulta, historial y seguimiento público de pedidos.
- **`entregas-service`** gestiona depósitos, vehículos, planificación de entregas, rutas y resolución de paradas.
- **`api-gateway`** expone las rutas permitidas y reenvía solicitudes autenticadas.
- **Keycloak** emite tokens OIDC/JWT para usuarios y clientes técnicos.
- **`llegoya-commons`** aporta DTOs, políticas y componentes de seguridad compartidos; es una dependencia JAR, no un servicio desplegable.
- **PostgreSQL** usa una base `llegoya_db` con esquemas independientes `pedidos` y `entregas`. Las referencias entre dominios se resuelven mediante APIs y no usan claves foráneas entre esquemas.

Entregas consulta OSRM para ruta y distancia, Open-Meteo para condiciones meteorológicas y Nominatim para geocodificación únicamente cuando faltan coordenadas y esa integración está habilitada. La [arquitectura C4](docs/ARQUITECTURA_C4.md) detalla actores, contenedores, puertos e integraciones.

Los actores de negocio son el **Cliente/Destinatario**, que consulta el seguimiento público, el **Operador Logístico**, que gestiona pedidos y planificación, y el **Repartidor**, que inicia y resuelve entregas. `ADMINISTRADOR` es un rol de Keycloak, sin autorización de negocio en la API.

## Instalación y Despliegue

1. Clonar el repositorio:
   ```bash
   git clone https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75.git
   ```

## Módulos y desarrollo local

El POM raíz agrupa los cuatro módulos y gestiona las versiones de sus dependencias. Las tres aplicaciones tienen arranque y pruebas de contexto propios. La seguridad JWT está configurada en el Gateway y en ambos servicios.

| Módulo | Responsabilidad | Puerto local |
|---|---|---|
| `llegoya-commons` | DTOs, políticas y utilidades compartidos; no se ejecuta como servicio. | — |
| `pedidos-service` | API MVC de pedidos, estados e historial. | `8081` |
| `entregas-service` | API MVC de depósitos, vehículos, rutas y entregas. | `8082` |
| `api-gateway` | API WebFlux con enrutamiento explícito. | `8080` |

La documentación técnica principal está en [DER](docs/DER.md), [estados y transiciones](docs/ESTADOS_Y_TRANSICIONES.md), [contratos internos](docs/CONTRATOS_INTERNOS.md), [seguridad](docs/SEGURIDAD_JWT_T12.md) y [datos de demo](docs/DEMO.md).

Instalá Git y el JDK 25. Los comandos usan el Maven Wrapper de la raíz y requieren acceso a Maven Central para la primera descarga.

Compilá, ejecutá las pruebas y empaquetá todos los módulos desde la raíz:

```powershell
.\mvnw.cmd clean verify
```

Para ejecutar solo las pruebas de Pedidos y de sus dependencias dentro del reactor:

```powershell
.\mvnw.cmd -pl pedidos-service -am test
```

Después de `verify`, ejecutá cada aplicación en una terminal propia:

```powershell
java -jar pedidos-service/target/pedidos-service-0.0.1-SNAPSHOT.jar
java -jar entregas-service/target/entregas-service-0.0.1-SNAPSHOT.jar
java -jar api-gateway/target/api-gateway-0.0.1-SNAPSHOT.jar
```

En Linux, usá `sh mvnw` en lugar de `.\mvnw.cmd`. La política directa de Pedidos y Entregas deniega OpenAPI, Swagger UI y Actuator.

## API Gateway

El Gateway usa WebFlux y Netty. Arranca en `127.0.0.1:8080` sin Pedidos, Entregas ni Keycloak. Las rutas del `application.yml` principal conservan los paths de [T04](docs/MATRIZ_Y_SEGURIDAD.md) sin agregar un prefijo `/api`. El Gateway compara el método y el path, y reenvía el path, la query y el cuerpo al servicio indicado.

| Destino | Recurso | Método | Paths |
|---|---|---|---|
| Pedidos | Pedidos | `GET` | `/pedidos` (sin `ids`), `/pedidos/{id}`, `/pedidos/{id}/historial-estados` |
| Pedidos | Pedidos | `POST` | `/pedidos` |
| Pedidos | Pedidos | `PUT` | `/pedidos/{id}` |
| Pedidos | Pedidos | `PATCH` | `/pedidos/{id}/cancelacion` |
| Pedidos | Seguimiento | `GET` | `/seguimiento/{token}` |
| Entregas | Depósitos | `GET` | `/depositos`, `/depositos/{idDeposito}` |
| Entregas | Depósitos | `POST` | `/depositos` |
| Entregas | Depósitos | `PUT` | `/depositos/{idDeposito}` |
| Entregas | Depósitos | `PATCH` | `/depositos/{idDeposito}/baja` |
| Entregas | Vehículos | `GET` | `/vehiculos`, `/vehiculos/{matricula}` |
| Entregas | Vehículos | `POST` | `/vehiculos` |
| Entregas | Vehículos | `PUT` | `/vehiculos/{matricula}` |
| Entregas | Vehículos | `PATCH` | `/vehiculos/{matricula}/disponibilidad`, `/vehiculos/{matricula}/baja` |
| Entregas | Entregas | `GET` | `/entregas`, `/entregas/{id}`, `/entregas/{id}/ruta`, `/entregas/{id}/paradas` |
| Entregas | Entregas | `POST` | `/entregas` |
| Entregas | Entregas | `PATCH` | `/entregas/{id}/inicio`, `/entregas/{id}/cierre` |
| Entregas | Paradas | `GET` | `/paradas`, `/paradas/{id}` |
| Entregas | Paradas | `PATCH` | `/paradas/{id}/entrega`, `/paradas/{id}/fallo` |

Los comandos `PATCH /pedidos/{id}/inicio-ruta`, `PATCH /pedidos/{id}/entrega` y `PATCH /pedidos/{id}/intento-fallido` quedan reservados a la comunicación directa entre servicios. `GET /pedidos?ids=...` pertenece al [contrato de consulta interna por lote](docs/CONTRATOS_INTERNOS.md#22-consulta-de-pedidos-por-lote-entregas-service--pedidos-service). El Gateway devuelve `404` si ese parámetro está presente y permite el listado externo sin `ids`. También devuelve `404` para combinaciones de método y path fuera de la tabla, incluidas las rutas de Swagger, OpenAPI y Actuator. El descubrimiento de rutas está desactivado.

| Variable | Destino local por defecto | Ejemplo para la red de Compose |
|---|---|---|
| `PEDIDOS_BASE_URL` | `http://127.0.0.1:8081` | `http://pedidos-service:8081` |
| `ENTREGAS_BASE_URL` | `http://127.0.0.1:8082` | `http://entregas-service:8082` |

El tiempo máximo de conexión es de 1000 ms y el de espera de respuesta es de 5 segundos. El vencimiento de la espera devuelve HTTP `504`. Una conexión rechazada devuelve un `5xx`.

Para probar el Gateway y empaquetar el reactor desde la raíz:

```powershell
.\mvnw.cmd -pl api-gateway -am test
.\mvnw.cmd clean verify
java -jar api-gateway/target/api-gateway-0.0.1-SNAPSHOT.jar
```

Las pruebas HTTP del Gateway verifican el enrutamiento, los filtros de acceso, el reenvío de método/path/query/cuerpo y los errores de conexión y timeout. Las operaciones de negocio están implementadas en ambos servicios.

El seguimiento admite acceso público. Consultá perfiles, variables de entorno y pruebas en la [guía de seguridad JWT](docs/SEGURIDAD_JWT_T12.md).

### OpenAPI y Swagger UI

Los contratos OpenAPI de los servicios incluyen operaciones, respuestas estándar `ErrorResponseDTO` y el esquema `BearerAuth` para JWT. En ejecución local, abrí el Swagger UI agregado del Gateway en `http://localhost:8080/swagger-ui.html`; el selector permite ver Pedidos y Entregas. Los documentos se enrutan por `GET /openapi/pedidos` y `GET /openapi/entregas`. Si ejecutás un servicio por separado, su UI está en `http://localhost:8081/swagger-ui.html` (Pedidos) o `http://localhost:8082/swagger-ui.html` (Entregas), y su JSON en `/v3/api-docs`.

Las rutas de documentación son públicas para facilitar la consulta del contrato; solo exponen la especificación y Swagger UI. Las operaciones funcionales siguen exigiendo los roles indicados, y Actuator y las rutas administrativas continúan fuera del catálogo del Gateway. En Compose, la UI del Gateway es el único punto publicado; los puertos de los servicios permanecen internos.

## Keycloak local

El realm de desarrollo y las pruebas de los flujos OIDC se ejecutan de forma independiente. Consultá la [guía de Keycloak](infra/keycloak/README.md) para importarlo y verificar los clientes.

## PostgreSQL local

Para iniciar Pedidos o Entregas con persistencia, levantá PostgreSQL y configurá las credenciales del servicio según la [guía de PostgreSQL](infra/postgres/README.md). Las pruebas de `entregas-service` activan por defecto el perfil Maven `test`, que usa H2 en memoria y desactiva Flyway; no requieren PostgreSQL.

La prueba de integración `PlanificacionHttpTest` de Entregas requiere PostgreSQL disponible en `127.0.0.1:5432` y las credenciales de desarrollo de `entregas_app` y `entregas_migrator`. Ejecutala desde la raíz con `./mvnw -pl entregas-service -am test` (`-am` también compila `llegoya-commons`). La prueba reemplaza `PEDIDOS_BASE_URL` por un servidor HTTP simulado y configura el secreto técnico, pero conserva el `PedidosClient` HTTP real.

### Pruebas de flujo T41

Las clases `PedidoFlujoCompletoT41HttpTest` y `EntregaFlujoCompletoT41HttpTest` están etiquetadas con JUnit `e2e`. Desde la raíz, ejecutá solo esas pruebas y sus dependencias con Maven Wrapper:

```powershell
.\mvnw.cmd -pl pedidos-service,entregas-service -am "-Dgroups=e2e" test
```

En Linux o macOS:

```bash
./mvnw -pl pedidos-service,entregas-service -am -Dgroups=e2e test
```

Se requiere JDK 25. `-am` incluye `llegoya-commons`; no se requieren Docker, PostgreSQL, Keycloak ni proveedores externos. La prueba de Entregas levanta la aplicación en un puerto aleatorio, usa H2 en memoria y sustituye los proveedores y `pedidos-service` por un servidor HTTP local de prueba. La prueba de Pedidos usa `MockMvc`, repositorios simulados en memoria y un cliente de depósitos simulado; no verifica persistencia JPA real ni integra ambos procesos en una única ejecución. Los resultados quedan en `entregas-service/target/surefire-reports` y `pedidos-service/target/surefire-reports`.

## Levantar toda la plataforma (Docker Compose)

### Prerrequisitos y alcance

Instalá Docker Desktop (o Docker Engine) con Docker Compose v2 y asegurate de que el daemon esté iniciado. Compose construye las tres aplicaciones desde el reactor Maven con JDK 25 dentro de los Dockerfiles; no hace falta instalar Java localmente. La primera compilación descarga dependencias e imágenes y requiere acceso a Internet.

Esta configuración raíz levanta la plataforma completa: PostgreSQL, Keycloak, Pedidos, Entregas y el Gateway. Los Compose de [PostgreSQL](infra/postgres/README.md) y [Keycloak](infra/keycloak/README.md) son opciones aisladas para desarrollar o probar esos componentes por separado.

Desde un clon limpio no es necesario crear `.env`:

```bash
docker compose up --build -d
```

Los defaults de `.env.example` son credenciales exclusivas para desarrollo local; no las uses en otros entornos. Si querés personalizarlas, copiá el archivo a `.env` y editá sus valores.

### Puertos y credenciales locales

| Servicio | Acceso desde el host | Credenciales de desarrollo |
|---|---|---|
| API Gateway | `http://localhost:8080` | — |
| Keycloak (administración local, loopback) | `http://127.0.0.1:8083` | `admin` / `admin_dev` |
| PostgreSQL (administración local, loopback) | `127.0.0.1:5433` | `postgres` / `llegoya_postgres_dev` |

Pedidos y Entregas no publican puertos al host; el Gateway y los servicios se comunican por la red privada de Compose. La base es `llegoya_db`; los roles fijos son `pedidos_app`, `pedidos_migrator`, `entregas_app` y `entregas_migrator`, con sus contraseñas de desarrollo visibles en `.env.example`. Los clientes técnicos importados en Keycloak son `llegoya-pedidos` (`pedidos_client_secret_dev`) y `llegoya-interno` (`entregas_client_secret_dev`). Estos secretos solo sirven con el realm de desarrollo importado con `--import-realm`; deben rotarse fuera de local.

PostgreSQL y Keycloak se publican únicamente en `127.0.0.1` para depuración y administración local. Keycloak usa `KC_DB=dev-file`, adecuado solo para esta ejecución local.

### Operación

```bash
docker compose ps
docker compose logs -f
docker compose down -v
```

`down -v` elimina también los volúmenes persistentes de PostgreSQL y Keycloak.

Los healthchecks HTTP aceptan las respuestas que indiquen que el servidor embebido está vivo y atendiendo (`200`, `401` o `403`; el Gateway también admite `404` en su endpoint de salud protegido). Compose espera la salud de Keycloak y los dos servicios antes de habilitar el Gateway. La ruta Actuator puede estar protegida por JWT; el healthcheck comprueba disponibilidad HTTP del servidor, no la salud funcional de dependencias externas.

El script opcional de verificación de permisos de PostgreSQL está montado en el contenedor. Para ejecutarlo manualmente:

```bash
docker compose exec postgres sh /opt/llegoya/verify-access.sh
```

### Smoke test: Gateway, token y llamadas entre servicios

Sin token, la ruta protegida de pedidos debe devolver `401`:

```bash
curl -i http://localhost:8080/pedidos
```

Obtené tokens técnicos desde el endpoint local de Keycloak. En PowerShell podés usar `curl.exe` y guardar el token de la respuesta JSON; en Bash, por ejemplo:

```bash
PEDIDOS_TOKEN=$(curl -s -X POST http://127.0.0.1:8083/realms/llegoya/protocol/openid-connect/token \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  -d 'grant_type=client_credentials' -d 'client_id=llegoya-pedidos' \
  -d 'client_secret=pedidos_client_secret_dev' | jq -r .access_token)

INTERNO_TOKEN=$(curl -s -X POST http://127.0.0.1:8083/realms/llegoya/protocol/openid-connect/token \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  -d 'grant_type=client_credentials' -d 'client_id=llegoya-interno' \
  -d 'client_secret=entregas_client_secret_dev' | jq -r .access_token)
```

Usá el token `llegoya-pedidos` para la llamada que Pedidos realiza hacia Entregas, y `llegoya-interno` para la llamada que Entregas realiza hacia Pedidos. Por ejemplo, `POST /pedidos` valida el depósito en Entregas y `POST /entregas` consulta en lote los pedidos en Pedidos. Ambos servicios solo son alcanzables por sus nombres DNS internos de Compose.

Para cargar el depósito, el vehículo y los dos pedidos de demostración después de que Flyway termine en ambos servicios, seguí [Datos de demostración local](docs/DEMO.md). La carga es opcional y manual.


## Contribuir

Consultá la [guía de contribución](CONTRIBUTING.md) para trabajar con ramas, revisiones y la definición de terminado.
