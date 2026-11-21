# PostgreSQL local para LlegoYa

T08 prepara `llegoya_db` en PostgreSQL 17.12 con un esquema por servicio. El contenedor se publica solo en `127.0.0.1:5432`. Pedidos y Entregas pueden arrancar por separado. Las tablas de dominio y las entidades JPA se agregarán en T13 y T14.

## Preparar y levantar PostgreSQL

Necesitás Docker Desktop con motor Linux y Docker Compose. Para ejecutar las aplicaciones, necesitás JDK 25 y el Maven Wrapper del repositorio. Si `docker info` no muestra una versión de servidor, iniciá Docker Desktop y esperá a que el motor responda.

Desde `infra/postgres`, copiá `.env.example` a `.env.local` y completá cinco contraseñas locales distintas. Guardalas en tu gestor de contraseñas. Si un valor contiene `$`, usá comillas simples en el archivo de Compose. Git ignora `.env` y `.env.local`.

```powershell
Copy-Item .env.example .env.local
# Completá el archivo local antes de iniciar.
docker compose --env-file .env.local config --quiet
docker compose --env-file .env.local up -d --wait
docker compose --env-file .env.local ps
```

La imagen oficial usa `POSTGRES_DB` para crear `llegoya_db`. En un volumen vacío, ejecuta `bootstrap.sql` con el administrador `postgres`. El script lee las variables de entorno con `\getenv` de `psql` y las usa como literales SQL escapados. El healthcheck comprueba que PostgreSQL acepta conexiones. La prueba de permisos comprueba la autenticación y autorización con los usuarios de cada servicio.

| Esquema | Usuario de ejecución | Usuario de migración |
|---|---|---|
| `pedidos` | `pedidos_app` | `pedidos_migrator` |
| `entregas` | `entregas_app` | `entregas_migrator` |

Los migradores poseen únicamente su esquema. Las aplicaciones reciben acceso a su esquema, CRUD en las tablas futuras de su migrador y `USAGE` en sus secuencias. Los roles de servicio carecen de acceso al otro esquema, de DDL en `public` y de privilegios de escritura sobre Flyway. Evitá compartir el usuario `postgres` con las aplicaciones y usar `docker compose config` sin `--quiet` con credenciales reales. Quien administra Docker en el equipo puede inspeccionar el entorno del contenedor.

## Ejecutar aplicaciones y Flyway

Desde la raíz, construí ambos JAR con `.\mvnw.cmd clean verify`. Antes de ejecutar cada JAR, exportá en su terminal las dos contraseñas con los mismos valores usados al inicializar la base.

| Variable | Pedidos | Entregas |
|---|---|---|
| Contraseña JDBC obligatoria | `PEDIDOS_APP_PASSWORD` | `ENTREGAS_APP_PASSWORD` |
| Contraseña Flyway obligatoria | `PEDIDOS_MIGRATOR_PASSWORD` | `ENTREGAS_MIGRATOR_PASSWORD` |
| URL opcional | `PEDIDOS_DB_URL` | `ENTREGAS_DB_URL` |
| Usuario JDBC opcional | `PEDIDOS_APP_USER` | `ENTREGAS_APP_USER` |
| Usuario Flyway opcional | `PEDIDOS_MIGRATOR_USER` | `ENTREGAS_MIGRATOR_USER` |

Podés introducir cada contraseña sin mostrarla ni escribirla en el historial de la terminal. En este ejemplo para Pedidos, repetí el bloque con `ENTREGAS` en una terminal propia si vas a iniciar Entregas.

```powershell
foreach ($name in 'PEDIDOS_APP_PASSWORD', 'PEDIDOS_MIGRATOR_PASSWORD') {
    $value = Read-Host $name -AsSecureString
    try {
        [Environment]::SetEnvironmentVariable($name, [Net.NetworkCredential]::new('', $value).Password, 'Process')
    } finally {
        $value.Dispose()
    }
}
java -jar pedidos-service/target/pedidos-service-0.0.1-SNAPSHOT.jar
```

Para Entregas ejecutá `java -jar entregas-service/target/entregas-service-0.0.1-SNAPSHOT.jar`. Los servicios siguen escuchando en `8081` y `8082`. La URL JDBC predeterminada es `jdbc:postgresql://127.0.0.1:5432/llegoya_db?connectTimeout=3&socketTimeout=10`. Hikari usa el esquema de la aplicación y Flyway se autentica por separado. Un error de conexión de Flyway o de migración impide el arranque. La prueba JDBC comprueba también la conexión con el rol de ejecución.

Flyway migra al arrancar y conserva un historial independiente en cada esquema. Primero crea `flyway_schema_history` y luego aplica `V1__permisos_de_ejecucion.sql`. V1 concede permisos predeterminados únicamente para objetos futuros creados por el migrador de ese esquema. El historial queda fuera de esos permisos. La inicialización mediante `schema.sql` y `clean` de Flyway están deshabilitados.

Melina agrega sus migraciones a `pedidos-service/src/main/resources/db/migration/` y Rivero a `entregas-service/src/main/resources/db/migration/`. Cada módulo puede comenzar sus migraciones de dominio con `V2__descripcion.sql` y avanzar de forma independiente. Una migración aplicada se conserva y los cambios se agregan en una versión posterior. Cuando cada servicio incorpore JPA, configurá `spring.jpa.hibernate.ddl-auto=validate` y dejá el DDL a Flyway.

## Verificar permisos y persistencia

Para que la prueba de integración arranque ambas aplicaciones en puertos HTTP dinámicos y compruebe las conexiones JDBC, exportá las cuatro contraseñas de los servicios en la misma terminal y ejecutá desde la raíz:

```powershell
.\mvnw.cmd -pl 'pedidos-service,entregas-service' -am '-Dtest=PostgresConnectionIT' test
```

Esta prueba requiere PostgreSQL activo. Las pruebas de contexto ordinarias se ejecutan sin base.

Una vez ejecutados ambos servicios con éxito, desde `infra/postgres` corré:

```powershell
docker compose --env-file .env.local exec -T postgres sh /opt/llegoya/verify-access.sh
```

El script crea tablas y secuencias descartables con ambos migradores, comprueba CRUD y uso de secuencias con ambos usuarios de ejecución y elimina las tablas al finalizar. Verifica que PostgreSQL rechace las operaciones cruzadas aun con nombre de esquema explícito, el DDL de los usuarios de ejecución, el DDL en `public`, la elevación a roles ajenos y la escritura del historial Flyway.

Para reiniciar conservando datos, usá `docker compose --env-file .env.local restart postgres`. Para probar un bootstrap limpio sin tocar el volumen principal, detené el proyecto habitual para liberar `5432` y levantá otro con un nombre de proyecto que no exista:

```powershell
docker compose --env-file .env.local stop
docker compose --env-file .env.local -p llegoya-t08-prueba-01 up -d --wait
# Volvé a arrancar Pedidos y Entregas para aplicar V1 y repetí el verificador.
docker compose --env-file .env.local -p llegoya-t08-prueba-01 exec -T postgres sh /opt/llegoya/verify-access.sh
docker compose --env-file .env.local -p llegoya-t08-prueba-01 stop
```

## Puerto alternativo para pruebas aisladas

Si otro servicio ocupa el puerto 5432, creá un override temporal fuera del repositorio y usá un nombre de proyecto nuevo. Desde `infra/postgres`, guardá lo siguiente en un archivo YAML temporal. Su ruta absoluta será `$override` en el ejemplo.

```yaml
services:
  postgres:
    ports: !override
      - "127.0.0.1:15432:5432"
```

```powershell
$project = 'llegoya-t08-prueba-' + [guid]::NewGuid().ToString('N')
docker compose --env-file .env.local -f compose.yml -f $override -p $project up -d --wait
```

En la terminal donde vas a ejecutar Maven, exportá las cuatro contraseñas de los servicios y estas URL. Ejecutá `PostgresConnectionIT` desde la raíz con el comando de la sección anterior.

```powershell
$env:PEDIDOS_DB_URL = 'jdbc:postgresql://127.0.0.1:15432/llegoya_db?connectTimeout=3&socketTimeout=10'
$env:ENTREGAS_DB_URL = $env:PEDIDOS_DB_URL
```

Para `exec`, `restart` o `stop`, usá los mismos archivos Compose y el mismo nombre de proyecto. Para un segundo volumen limpio, detené solo ese proyecto y repetí con otro nombre. Limpiá las URL de la terminal al terminar para volver a la configuración predeterminada.

## Resultados de la validación local

El 21 de noviembre de 2026 se verificó PostgreSQL 17.12 en dos volúmenes nuevos e independientes, con el puerto alternativo en loopback. El bootstrap creó la base, ambos esquemas y los cuatro roles. El verificador de permisos confirmó CRUD y secuencias propias y rechazo de accesos cruzados, DDL indebido y escritura en el historial Flyway.

Flyway aplicó V1 en cada esquema y confirmó que no había migraciones pendientes al reiniciar las aplicaciones. Se ejecutaron cuatro pruebas JDBC, una por servicio y volumen, sin fallas ni omisiones. El reinicio de PostgreSQL conservó el dato de prueba. Los proyectos temporales se retiraron y el `clean verify` final aprobó las tres pruebas de contexto del reactor.

Cambiar una contraseña en `.env.local` no cambia la contraseña de un rol ya inicializado. Para rotarla en una base existente, coordiná el cambio del rol y del consumidor. T36 puede reutilizar la imagen, el bootstrap y los esquemas y apuntar las URL JDBC al nombre del servicio PostgreSQL en Compose. La publicación de `5432` se reserva al entorno local.

Las pruebas de contexto del reactor arrancan sin una base. Desde la raíz ejecutá `.\mvnw.cmd -pl 'pedidos-service,entregas-service' -am test` y `.\mvnw.cmd clean verify`.
