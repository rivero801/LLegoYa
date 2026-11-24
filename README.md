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

## Requisitos y versiones declaradas

| Componente | Versión declarada o fijada en el repositorio | Alcance |
|---|---|---|
| Java/JDK | **25** (`java.version` en el POM raíz; imagen `eclipse-temurin:25-jdk`) | Compilar y ejecutar las aplicaciones localmente. Los Dockerfiles fijan digest de las imágenes JDK/JRE. |
| Maven Wrapper | Distribución **Apache Maven 3.10.0**; Wrapper **3.3.4** | `mvnw` / `mvnw.cmd` descarga Maven si no está disponible en caché. No hace falta instalar Maven globalmente. |
| Spring Boot | **4.1.2** | Parent y gestión de dependencias en el POM raíz. |
| Spring Cloud | **2025.1.4** | BOM gestionado desde el POM raíz; lo usa el Gateway. |
| Springdoc OpenAPI | **3.2.0** | Versión compartida por Gateway y servicios. |
| PostgreSQL | Imagen **17.12-bookworm**, fijada por digest | Compose raíz: base `llegoya_db`, esquemas `pedidos` y `entregas`. |
| Keycloak | Imagen **26.8.2**, fijada por digest | Realm local `llegoya`; desarrollo HTTP en loopback. |
| H2 | Solo pruebas; versión gestionada por el BOM de Spring Boot, sin versión propia en los POM | Base en memoria; no abre puerto ni reemplaza PostgreSQL en ejecución normal. |
| Docker Engine / Compose | El repositorio requiere motor Linux y Compose v2; no fija una versión exacta | Para la ejecución completa con Docker Desktop o Docker Engine. |
| Node.js | **22 o posterior** para las verificaciones OIDC documentadas | Solo hace falta para `infra/keycloak/verify-oidc.mjs` y la adquisición PKCE del documento T46. |

Las versiones de Docker Engine, Compose y H2 no están fijadas directamente por el repositorio; la tabla indica ese límite en lugar de asumir versiones externas.

## Módulos y desarrollo local

El POM raíz agrupa los cuatro módulos y gestiona las versiones de sus dependencias. Las tres aplicaciones tienen arranque y pruebas de contexto propios. La seguridad JWT está configurada en el Gateway y en ambos servicios.

| Componente | Puerto local / Compose | Persistencia | Responsabilidad |
|---|---|---|---|
| `api-gateway` | `8080` local y host; único API publicado por el Compose raíz | Ninguna | Rutas externas permitidas, validación JWT y documentación OpenAPI agregada. |
| `pedidos-service` | `8081` local; `8081` interno en Compose, no publicado al host | PostgreSQL `llegoya_db`, esquema `pedidos` | Pedidos, estados, historial, contador de intentos y ledger de comandos. |
| `entregas-service` | `8082` local; `8082` interno en Compose, no publicado al host | PostgreSQL `llegoya_db`, esquema `entregas` | Depósitos, vehículos, planificación, reservas, entregas, paradas y outbox T35. |
| PostgreSQL | `5432` dentro de Compose; `127.0.0.1:5433` desde el host por defecto | Volumen `postgres-data` | Base compartida con esquemas y usuarios separados por servicio. |
| Keycloak | `8080` dentro de Compose; `127.0.0.1:8083` desde el host por defecto | Volumen `keycloak-data`, almacenamiento local `dev-file` | Emisión OIDC/JWT y cuentas/roles de desarrollo. |
| H2 | Sin puerto; instancia en memoria durante pruebas | Temporal por proceso de test | Sustituto de PostgreSQL solo en pruebas que activan el perfil Maven `test`. |
| `llegoya-commons` | Sin puerto; JAR dentro del reactor Maven | Ninguna | DTOs, políticas de acceso, errores y clientes técnicos compartidos. |
| OSRM / Open-Meteo / Nominatim | APIs externas, sin puerto del proyecto | Ninguna | Ruteo y clima durante planificación; geocodificación opcional. Nominatim está apagado por defecto. |

La documentación está organizada por arquitectura, contratos, comportamiento, seguridad, pruebas y defensa. El índice completo aparece al final de este README.

El reactor compila `llegoya-commons` antes de los módulos que lo consumen. Ejecutado desde la raíz, Maven resuelve todos los módulos en el mismo reactor; **no es necesario ejecutar `install` por separado**.

Para compilar en el host, instalá Git y JDK 25. Los comandos usan el Maven Wrapper y requieren acceso a Maven Central para la primera descarga. Para usar el Compose completo, no hace falta instalar Java localmente: los Dockerfiles construyen con JDK 25.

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

Para arrancar los tres JAR fuera de Docker, usá terminales separadas después de configurar las credenciales y URLs JDBC que aparecen en `application.properties`. Las variables de `.env.example` son consumidas automáticamente por Docker Compose; **Java no carga ese archivo por sí solo**. Para una primera ejecución reproducible, preferí el Compose completo descrito abajo.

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

`PlanificacionHttpTest` es una prueba HTTP de integración contra PostgreSQL. La suite Maven la omite cuando no se configura `ENTREGAS_DB_URL`; con la variable presente, también requiere `ENTREGAS_APP_USER`, `ENTREGAS_APP_PASSWORD`, `ENTREGAS_MIGRATOR_USER` y `ENTREGAS_MIGRATOR_PASSWORD`. El Compose raíz publica PostgreSQL en `127.0.0.1:5433` por defecto (el Compose aislado de `infra/postgres` usa `5432`). Después de iniciar la base, podés configurar los defaults locales en PowerShell así:

```powershell
$env:ENTREGAS_DB_URL = 'jdbc:postgresql://127.0.0.1:5433/llegoya_db'
$env:ENTREGAS_APP_USER = 'entregas_app'
$env:ENTREGAS_APP_PASSWORD = 'entregas_app_dev'
$env:ENTREGAS_MIGRATOR_USER = 'entregas_migrator'
$env:ENTREGAS_MIGRATOR_PASSWORD = 'entregas_migrator_dev'
```

Luego ejecutá desde la raíz `.\mvnw.cmd -pl entregas-service -am -Dtest=PlanificacionHttpTest -Dsurefire.failIfNoSpecifiedTests=false test` (`-am` también compila `llegoya-commons`; el flag permite que Commons continúe aunque ese filtro no seleccione tests allí). La prueba reemplaza `PEDIDOS_BASE_URL` por un servidor HTTP simulado y configura el secreto técnico, pero conserva el `PedidosClient` HTTP real.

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

Desde un clon limpio no es necesario crear `.env`. El Compose raíz carga el bootstrap de PostgreSQL, inicia Keycloak con el realm local y ejecuta Flyway desde cada servicio:

```powershell
docker compose config --quiet
docker compose up --build -d
docker compose ps
```

Esperá a que los cinco servicios estén `healthy` antes de usar el Gateway. La primera compilación e inicio descarga imágenes y dependencias; requiere acceso a Internet. Los valores de `.env.example` son solo para desarrollo. Si necesitás personalizarlos, ejecutá `Copy-Item .env.example .env` en PowerShell (o `cp .env.example .env` en Bash), editá `.env` y luego levantá la plataforma.

### Variables de entorno del Compose raíz

El Compose ya ofrece defaults, así que estas variables no son obligatorias en una instalación local nueva. Los secretos siguientes son públicos dentro del repositorio y solo sirven para desarrollo; no los reutilices fuera de ese entorno.

| Variable | Default efectivo en Compose | Uso |
|---|---|---|
| `GATEWAY_PORT` | `8080` | Puerto del Gateway en el host. |
| `POSTGRES_PORT` | `5433` | Puerto de PostgreSQL en `127.0.0.1`. Dentro de Compose escucha en `5432`. |
| `POSTGRES_PASSWORD` | `llegoya_postgres_dev` | Usuario administrador local `postgres`. |
| `PEDIDOS_APP_PASSWORD` / `PEDIDOS_MIGRATOR_PASSWORD` | `pedidos_app_dev` / `pedidos_migrator_dev` | Usuarios de ejecución y migración del esquema `pedidos`. |
| `ENTREGAS_APP_PASSWORD` / `ENTREGAS_MIGRATOR_PASSWORD` | `entregas_app_dev` / `entregas_migrator_dev` | Usuarios de ejecución y migración del esquema `entregas`. |
| `KEYCLOAK_PORT` | `8083` | Puerto de administración/OIDC desde el host. Dentro de Compose escucha en `8080`. |
| `KEYCLOAK_HOSTNAME` | `http://127.0.0.1:8083` | Hostname público local del realm. |
| `KC_BOOTSTRAP_ADMIN_USERNAME` / `KC_BOOTSTRAP_ADMIN_PASSWORD` | `admin` / `admin_dev` | Administración local de Keycloak; se aplican al inicializar su volumen. |
| `LLEGOYA_SECURITY_JWT_ISSUER` | `http://127.0.0.1:8083/realms/llegoya` | Issuer esperado por los tres procesos. |
| `LLEGOYA_SECURITY_JWT_JWK_SET_URI` | `http://keycloak:8080/realms/llegoya/protocol/openid-connect/certs` | JWKS por DNS interno de Compose. |
| `LLEGOYA_TOKEN_URI` | `http://keycloak:8080/realms/llegoya/protocol/openid-connect/token` | Emisión de tokens técnicos. |
| `LLEGOYA_PEDIDOS_CLIENT_SECRET` / `LLEGOYA_ENTREGAS_CLIENT_SECRET` | `pedidos_client_secret_dev` / `entregas_client_secret_dev` | Cuentas técnicas de los servicios, solo con el realm local importado. |
| `NOMINATIM_ENABLED` / `NOMINATIM_BASE_URL` | `false` / vacío | Nominatim permanece deshabilitado hasta configurar una instancia autorizada. |
| `NOMINATIM_CONNECT_TIMEOUT` / `NOMINATIM_READ_TIMEOUT` | `2s` / `5s` | Timeouts si se habilita Nominatim. |
| `OSRM_BASE_URL` / `OSRM_CONNECT_TIMEOUT` / `OSRM_READ_TIMEOUT` | `https://router.project-osrm.org` / `2s` / `5s` | Ruteo usado al planificar. |
| `OPEN_METEO_BASE_URL` / `OPEN_METEO_CONNECT_TIMEOUT` / `OPEN_METEO_READ_TIMEOUT` | `https://api.open-meteo.com` / `2s` / `5s` | Evaluación climática usada al planificar. |
| `JAVA_OPTS_APPEND` | `-XX:-UseBASE64Intrinsics` | Opción local de la JVM de Keycloak definida por el Compose. |

Los valores son los de `.env.example`, salvo `GATEWAY_PORT`, que se define como `8080` en el Compose raíz. Si no existe `.env`, Compose aplica esos defaults directamente.

El cliente de OSRM solicita `Accept-Encoding: identity` porque el servidor público puede etiquetar un cuerpo gzip como `deflate`.

**Deuda técnica de planificación.** El Gateway espera 5 segundos, mientras que los reintentos de OSRM y las consultas secuenciales a otros servicios pueden superar ese tiempo. El Gateway puede responder 504 mientras Entregas sigue procesando. Queda pendiente coordinar los plazos y ajustar los reintentos a los fallos de lectura recuperables y a los límites del proveedor.

Las URLs internas de Pedidos y Entregas (`http://pedidos-service:8081` y `http://entregas-service:8082`) están fijadas dentro del Compose. Para ejecución con `java -jar`, las aplicaciones no leen `.env`: exportá explícitamente las variables JDBC, JWT y secretos que correspondan; los POM y `application.properties` describen los nombres y defaults.

### Puertos y credenciales locales

| Servicio | Acceso desde el host | Credenciales de desarrollo |
|---|---|---|
| API Gateway | `http://localhost:8080` | — |
| Keycloak (administración local, loopback) | `http://127.0.0.1:8083` | `admin` / `admin_dev` |
| PostgreSQL (administración local, loopback) | `127.0.0.1:5433` | `postgres` / `llegoya_postgres_dev` |

Pedidos y Entregas no publican puertos al host; el Gateway y los servicios se comunican por la red privada de Compose. La base es `llegoya_db`; los roles fijos son `pedidos_app`, `pedidos_migrator`, `entregas_app` y `entregas_migrator`, con sus contraseñas de desarrollo visibles en `.env.example`. Los clientes técnicos importados en Keycloak son `llegoya-pedidos` (`pedidos_client_secret_dev`) y `llegoya-interno` (`entregas_client_secret_dev`). Estos secretos solo sirven con el realm de desarrollo importado con `--import-realm`; deben rotarse fuera de local.

PostgreSQL y Keycloak se publican únicamente en `127.0.0.1` para depuración y administración local. Keycloak usa `KC_DB=dev-file`, adecuado solo para esta ejecución local.

El bootstrap crea la base, esquemas y usuarios. Las migraciones Flyway se ejecutan al iniciar los servicios. Los datos funcionales no se cargan automáticamente: para preparar la demo después de que todo esté saludable, ejecutá los pasos de [DEMO.md](docs/DEMO.md). En esa guía se carga `infra/postgres/demo-data.sql` manualmente con el usuario local `postgres`.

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

## Checklist pre-defensa

- [ ] Confirmar que Docker Engine está iniciado y que están libres los puertos `8080`, `8083` y `5433` del host. Para el callback PKCE del demo T46, liberar también `8090`.
- [ ] Desde la raíz, ejecutar `docker compose config --quiet` y `docker compose up --build -d`; confirmar que los cinco contenedores están `healthy` con `docker compose ps`.
- [ ] Decidir si se necesita una base nueva. `docker compose down -v` borra los volúmenes locales de PostgreSQL y Keycloak; después hay que iniciar de nuevo y esperar las migraciones.
- [ ] Cargar `infra/postgres/demo-data.sql` siguiendo [DEMO.md](docs/DEMO.md). Confirmar depósito `990001`, vehículo `AE123BC` y pedidos `990001`/`990002` en estado `PENDIENTE`.
- [ ] Confirmar usuarios funcionales de Keycloak y sus roles `OPERADOR_LOGISTICO` y `REPARTIDOR`; la importación del realm no crea esos usuarios.
- [ ] Probar `GET http://localhost:8080/pedidos` sin token: debe responder `401`, señal de que el Gateway atiende y protege la ruta.
- [ ] Tener a mano tokens/flujo PKCE, cliente HTTP y comandos SQL del escenario elegido. No mostrar ni compartir tokens durante la exposición.
- [ ] Si se mostrará T46, verificar acceso a OSRM y Open-Meteo, preparar una entrega de una sola parada y ensayar la caída/reanudación de Pedidos según [DEFENSA_CONSISTENCIA_T46.md](docs/DEFENSA_CONSISTENCIA_T46.md).
- [ ] Abrir los diagramas y documentación necesarios antes de compartir pantalla; tener una alternativa de explicación si las APIs externas no permiten planificar en ese momento.

## Guion sugerido para la presentación conjunta

1. **Arquitectura e infraestructura:** presentar [ARQUITECTURA_C4.md](docs/ARQUITECTURA_C4.md), los puertos, la red Compose, PostgreSQL con esquemas `pedidos`/`entregas`, Keycloak y los proveedores externos.
2. **Pedidos y seguridad:** mostrar alta/consulta/seguimiento, estados e historial; explicar roles funcionales y tokens usando [SEGURIDAD_JWT_T12.md](docs/SEGURIDAD_JWT_T12.md) y [TRAZABILIDAD_PEDIDOS_T45.md](docs/TRAZABILIDAD_PEDIDOS_T45.md).
3. **Planificación y recorrido:** recorrer depósito, vehículo, reservas, planificación, inicio y resolución de paradas; señalar contratos entre servicios y transiciones con [CONTRATOS_INTERNOS.md](docs/CONTRATOS_INTERNOS.md) y [ESTADOS_Y_TRANSICIONES.md](docs/ESTADOS_Y_TRANSICIONES.md).
4. **Consistencia y recuperación:** ejecutar el caso de caída de Pedidos de T46. Mostrar la fila durable en outbox, la respuesta temporal, recuperación al volver el servicio y el contador/ledger sin doble aplicación. Aclarar que la garantía outbox cubre el intento fallido T35; el documento detalla los límites de inicio y entrega exitosa.
5. **Validación y cierre:** presentar las pruebas ejecutadas que correspondan, sus límites y decisiones de diseño; cerrar con el estado final de los datos y preguntas.

Una persona puede cubrir varios bloques. Si el equipo tiene menos de cuatro expositores, juntar bloques consecutivos; cada integrante debe poder explicar el recorrido completo de la solicitud desde el Gateway hasta las escrituras de ambos esquemas y el caso de recuperación.

## Índice de documentación

### Arquitectura, datos y contratos

| Documento | Tema |
|---|---|
| [Arquitectura C4](docs/ARQUITECTURA_C4.md) | Contexto, contenedores, puertos, rutas e integraciones. |
| [DER](docs/DER.md) | Entidades, tablas, claves y propiedad de datos. |
| [Contratos internos](docs/CONTRATOS_INTERNOS.md) | Consultas y comandos HTTP entre Pedidos y Entregas. |
| [Estados y transiciones](docs/ESTADOS_Y_TRANSICIONES.md) | Reglas y cambios de estado de pedidos, entregas y paradas. |
| [Matriz de rutas y seguridad](docs/MATRIZ_Y_SEGURIDAD.md) | Rutas externas, métodos y roles. |

### Ejecución, seguridad y API

| Documento | Tema |
|---|---|
| [Datos de demostración](docs/DEMO.md) | Carga manual del depósito, vehículo y pedidos de prueba. |
| [Seguridad JWT T12](docs/SEGURIDAD_JWT_T12.md) | Emisor, audiencia, roles y verificación JWT. |
| [API Pedidos T15](docs/API_PEDIDOS_T15.md) | Contratos de pedidos e historial. |
| [API Pedidos T16](docs/API_PEDIDOS_T16.md) | Seguimiento público y contrato relacionado. |
| [APIs externas T44](docs/api_externas/T44_Documentation.md) | Integraciones de geocodificación, ruta y clima. |

### Consistencia, validación y defensa

| Documento | Tema |
|---|---|
| [T45: trazabilidad de pedidos](docs/TRAZABILIDAD_PEDIDOS_T45.md) | Estado vigente, historial y contador de intentos. |
| [Idempotencia y recuperación](docs/IDEMPOTENCIA_Y_RECUPERACION.md) | Garantías y límites implementados para comandos distribuidos. |
| [Defensa de consistencia T46](docs/DEFENSA_CONSISTENCIA_T46.md) | Reintentos, outbox y demo reproducible de caída de Pedidos. |
| [Pruebas de clima y APIs T40](docs/TESTS_CLIMA_APIS_T40.md) | Cobertura, escenarios y comandos de pruebas de integraciones. |

### Guías de infraestructura

- [PostgreSQL local](infra/postgres/README.md)
- [Keycloak local](infra/keycloak/README.md)


## Contribuir

Consultá la [guía de contribución](CONTRIBUTING.md) para trabajar con ramas, revisiones y la definición de terminado.
