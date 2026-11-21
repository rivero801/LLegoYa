# Keycloak para desarrollo local

Keycloak inicia de forma independiente del Gateway, Pedidos y Entregas. Requiere Docker Desktop con el motor Linux disponible y Docker Compose. Para las verificaciones OIDC se necesita Node.js 22 o posterior. El puerto `8083` se usa para Keycloak y el `8090` para el callback local de prueba.

## Arranque y parada

Desde `infra/keycloak`, copiá el ejemplo con `Copy-Item .env.example .env.local`. Editá `.env.local` en tu equipo y completá el usuario y la contraseña de bootstrap con valores locales propios. Elegí una contraseña fuerte con tu gestor y, si contiene caracteres especiales de Compose como `$`, escribila entre comillas simples en el archivo. Git ignora `.env.local`. Las credenciales de bootstrap se aplican al inicializar un almacenamiento nuevo.

```powershell
docker context show
docker info --format '{{.ServerVersion}} {{.OSType}}'
docker compose --env-file .env.local config --quiet
docker compose --env-file .env.local up -d
docker compose --env-file .env.local logs keycloak
node verify-oidc.mjs discovery
```

Si el contexto `desktop-linux` no puede conectarse a `dockerDesktopLinuxEngine`, abrí **Docker Desktop** desde Inicio o ejecutá `docker desktop start`. Esperá a que indique que el motor está iniciado y repetí `docker info`. Las pruebas que requieren Keycloak dependen de que la comprobación indique una versión de servidor y `linux`.

- Abrí la [consola de administración local](http://127.0.0.1:8083/admin/).
- Consultá el [documento de descubrimiento OIDC](http://127.0.0.1:8083/realms/llegoya/.well-known/openid-configuration).
- Para detener el servicio conservando los datos, ejecutá `docker compose --env-file .env.local stop`.

La imagen oficial fija Keycloak 26.8.2 por digest. El servidor escucha en loopback desde Windows y usa HTTP y `start-dev` solo para desarrollo. El volumen conserva la base `dev-file`. Mantené los secretos y tokens fuera de Git, de los logs y de las capturas. La consola y sus credenciales tienen acceso administrativo local.

## Realm y cuentas de prueba

En la consola de administración, elegí el realm `llegoya`. En **Realm roles**, comprobá los tres roles de aplicación. En **Users → Add user**, creá las cuentas habilitadas de la tabla. Usá datos ficticios si el formulario requiere nombre o correo. En **Credentials**, asigná una contraseña local temporal y cambiala en el primer login. En **Role mapping**, asigná solamente el rol funcional indicado. Los roles incorporados de Keycloak pueden aparecer en la consola, pero los clientes están limitados a los roles de aplicación que necesitan. Revisá que las cuentas carezcan de roles de `realm-management`.

| Usuario | Rol funcional |
|---|---|
| `admin-prueba` | `ADMINISTRADOR` |
| `operador-prueba` | `OPERADOR_LOGISTICO` |
| `repartidor-prueba` | `REPARTIDOR` |

En **Clients**, verificá lo siguiente:

- **`llegoya-web`** es público. Tiene Standard Flow y PKCE `S256` obligatorio, callback exacto `http://127.0.0.1:8090/callback` y origen web exacto `http://127.0.0.1:8090`. Los mappers agregan `llegoya-api` y el rol funcional al access token. Implicit, Direct Access Grants, service account y Full Scope Allowed están desactivados.
- **`llegoya-interno`** es confidencial. Tiene service account para Client Credentials y audiencia `llegoya-api-interna`. Standard Flow, Implicit, Direct Access Grants y Full Scope Allowed están desactivados. En **Service account roles**, verificá la ausencia de roles funcionales y administrativos incluso entre las asignaciones heredadas.
- En **Credentials** de `llegoya-interno`, obtené el secreto generado por Keycloak para tu instalación. El JSON omite el secreto y Keycloak lo genera al crear el cliente. Si necesitás reemplazarlo, regeneralo desde esa pestaña y actualizá la copia de tu gestor local.

## Verificación OIDC

Con Keycloak iniciado, ejecutá los siguientes comandos **uno por vez**. Para cada invocación, abrí el enlace que muestra el script y usá la cuenta que corresponde al rol. El callback escucha solo en loopback durante la prueba. El script valida la firma RS256 con el JWKS local, el issuer, la audiencia, el cliente autorizado, el vencimiento y los roles. Solo informa el resultado y los claims esperados.

```powershell
node verify-oidc.mjs user ADMINISTRADOR
node verify-oidc.mjs user OPERADOR_LOGISTICO
node verify-oidc.mjs user REPARTIDOR
node verify-oidc.mjs pkce-negative
```

En la última prueba podés usar cualquiera de las tres cuentas. El script solicita un código nuevo con PKCE S256 y omite el `code_verifier` al canjearlo. Debe informar que Keycloak rechazó el intercambio.

Para obtener el token de servicio, ingresá el secreto mediante un prompt enmascarado de PowerShell y pasalo por entrada estándar. El script también confirma el rechazo de un secreto incorrecto y comprueba que el token válido carece de roles funcionales.

```powershell
$localSecret = Read-Host 'Secreto local de llegoya-interno' -AsSecureString
try {
    ([System.Net.NetworkCredential]::new('', $localSecret)).Password | node verify-oidc.mjs service
} finally {
    $localSecret.Dispose()
    Remove-Variable localSecret
}
```

## Comprobar la JVM y repetir la importación

El aviso de Keycloak identifica el runtime corregido para CVE-2026-114938. El Compose añade la mitigación `-XX:-UseBASE64Intrinsics` mientras se comprueba el runtime y conserva las demás opciones que se indiquen en `JAVA_OPTS_APPEND`. El primer comando muestra la versión del Java incluido en la imagen. El segundo consulta el flag en la JVM que está ejecutando el servidor y debe mostrar `UseBASE64Intrinsics = false`.

```powershell
docker compose --env-file .env.local exec -T keycloak java -version
docker compose --env-file .env.local exec -T keycloak jcmd io.quarkus.bootstrap.runner.QuarkusEntryPoint VM.flags -all |
    Select-String UseBASE64Intrinsics
```

Keycloak omite la importación si el realm ya existe. Para volver a probar la importación, detené primero el proyecto habitual para liberar `8083`. Usá un nombre de proyecto nuevo para que Compose cree su propio volumen, y detenelo al terminar. Si repetís la prueba, elegí otro nombre de proyecto.

```powershell
docker compose --env-file .env.local stop
docker compose --env-file .env.local -p llegoya-t11-import-01 up -d
docker compose --env-file .env.local -p llegoya-t11-import-01 logs keycloak
node verify-oidc.mjs discovery
docker compose --env-file .env.local -p llegoya-t11-import-01 stop
```

En la consola comprobá que existen los roles y clientes, que las cuentas de prueba todavía no fueron creadas y que el cliente confidencial tiene un secreto de la instancia nueva. Recreá las cuentas si necesitás repetir los flujos. Los dos volúmenes conservan sus datos.

## Resultados de la validación local

El 20 de noviembre de 2026 comprobamos el arranque de Keycloak 26.8.2 y la importación de `llegoya` en dos volúmenes nuevos e independientes. Discovery, issuer y JWKS respondieron correctamente en ambos. El runtime fue OpenJDK 21.0.13.1 y la JVM en ejecución informó `UseBASE64Intrinsics = false`.

- Authorization Code con PKCE S256 pasó para los tres roles mediante la automatización del formulario y el callback local. Se verificaron la firma, la audiencia `llegoya-api` y el rol esperado. El canje sin `code_verifier` fue rechazado.
- Client Credentials pasó en ambos volúmenes con la audiencia `llegoya-api-interna`. Un secreto incorrecto fue rechazado y la cuenta de servicio carecía de roles funcionales y administrativos. Cada importación generó un secreto propio.

## Contrato para T12 y T36

El issuer local es `http://127.0.0.1:8083/realms/llegoya`. Usá el access token como bearer token. La audiencia funcional es `llegoya-api` y la técnica provisional es `llegoya-api-interna`. `azp` identifica al cliente que obtuvo el token y `realm_access.roles` contiene los roles funcionales del usuario. T12 debe validar la firma, issuer, audiencia, vigencia y autorización correspondiente en los receptores. T12 y T36 deberán revisar el hostname canónico, la audiencia por servicio, las identidades de servicio y el acceso a JWKS desde la red de Compose.

[Importación de realms](https://www.keycloak.org/server/importExport) · [Aviso de seguridad de la JVM](https://www.keycloak.org/2026/11/java4shell-vulnerability-cve-2026-114938).
