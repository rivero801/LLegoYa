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

En la consola de administración, elegí el realm `llegoya`. En **Realm roles**, comprobá los tres roles funcionales y el rol técnico `INTERNAL_SERVICE`. En **Users → Add user**, creá las cuentas habilitadas de la tabla. Usá datos ficticios si el formulario requiere nombre o correo. En **Credentials**, asigná una contraseña local temporal y cambiala en el primer login. En **Role mapping**, asigná solamente el rol funcional indicado. Los roles incorporados de Keycloak pueden aparecer en la consola, pero los clientes están limitados a los roles de aplicación que necesitan. Revisá que las cuentas carezcan de roles de `realm-management`.

| Usuario | Rol funcional |
|---|---|
| `admin-prueba` | `ADMINISTRADOR` |
| `operador-prueba` | `OPERADOR_LOGISTICO` |
| `repartidor-prueba` | `REPARTIDOR` |

En **Clients**, verificá lo siguiente:

- **`llegoya-web`** es público. Tiene Standard Flow y PKCE `S256` obligatorio, callback exacto `http://127.0.0.1:8090/callback` y origen web exacto `http://127.0.0.1:8090`. Los mappers agregan `llegoya-api` y el rol funcional al access token. Implicit, Direct Access Grants, service account y Full Scope Allowed están desactivados.
- **`llegoya-interno`** (Entregas) y **`llegoya-pedidos`** (Pedidos) son confidenciales. Sus cuentas de servicio usan Client Credentials con audiencia `llegoya-api-interna`. Standard Flow, Implicit, Direct Access Grants y Full Scope Allowed están desactivados. El export asigna `INTERNAL_SERVICE` a cada cuenta y a su alcance. En **Service account roles**, verificá que las cuentas carezcan de roles funcionales y administrativos, incluidas las asignaciones heredadas.
- En **Credentials**, obtené por separado los secretos generados para `llegoya-interno` y `llegoya-pedidos`. El JSON omite ambos valores. Si necesitás rotar uno, actualizalo en Keycloak y en la configuración del servicio correspondiente.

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
    ([System.Net.NetworkCredential]::new('', $localSecret)).Password | node verify-oidc.mjs service llegoya-interno
} finally {
    $localSecret.Dispose()
    Remove-Variable localSecret
}
```

Repetí la prueba con el secreto de `llegoya-pedidos` y el comando `node verify-oidc.mjs service llegoya-pedidos`. Ambos tokens deben contener exclusivamente el rol de realm `INTERNAL_SERVICE`.

## Actualizar un realm existente de T11

Keycloak importa `llegoya-realm.json` solo cuando el realm todavía no existe. Si ya hay un volumen `keycloak-data`, cambiar el secreto en ese JSON no cambia el secreto guardado en Keycloak. En Compose, `LLEGOYA_ENTREGAS_CLIENT_SECRET` debe coincidir con el secreto actual del cliente `llegoya-interno`; si no coincide, las llamadas de Entregas a Pedidos fallan y la planificación responde `503`. Para conservar el realm y sus usuarios, copiá el secreto actual desde **Clients → llegoya-interno → Credentials** a `.env` como `LLEGOYA_ENTREGAS_CLIENT_SECRET=...` y recreá solo `entregas-service`. No hace falta eliminar volúmenes.

El arranque con `--import-realm` conserva el realm existente. Para aplicar T12, obtené un token administrativo de corta duración con permiso para gestionar clientes, usuarios y roles del realm `llegoya`. Pasalo por stdin al script. El script crea el rol y el cliente faltantes, ajusta la configuración técnica y agrega las asignaciones necesarias. Conserva el secreto del cliente existente, los usuarios y el cliente web. Si detecta roles funcionales o administrativos en una cuenta técnica, informa la condición para que se revise su asignación.

```powershell
$token = Read-Host 'Token administrativo de corta duración' -AsSecureString
try {
    ([System.Net.NetworkCredential]::new('', $token)).Password | node provision-t12.mjs
} finally {
    $token.Dispose()
    Remove-Variable token
}
```

Podés repetir el procedimiento con el mismo estado. A continuación, verificá discovery, los dos clientes técnicos y el login web. `LLEGOYA_OIDC_ISSUER` permite señalar una instancia descartable o un servidor HTTPS. Usá HTTP solo por loopback. En producción, T36 define el origen canónico y la conectividad interna.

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

En la consola comprobá que existen los roles y clientes, que las cuentas de prueba todavía no fueron creadas y que cada cliente confidencial tiene su propio secreto de la instancia nueva. Recreá las cuentas si necesitás repetir los flujos. Los dos volúmenes conservan sus datos.

## Resultados de la validación local

El 20 de noviembre de 2026 comprobamos el arranque de Keycloak 26.8.2 y la importación de `llegoya` en dos volúmenes nuevos e independientes. Discovery, issuer y JWKS respondieron correctamente en ambos. El runtime fue OpenJDK 21.0.13.1 y la JVM en ejecución informó `UseBASE64Intrinsics = false`.

- Authorization Code con PKCE S256 pasó para los tres roles mediante la automatización del formulario y el callback local. Se verificaron la firma, la audiencia `llegoya-api` y el rol esperado. El canje sin `code_verifier` fue rechazado.
- Client Credentials pasó en ambos volúmenes con la audiencia `llegoya-api-interna`. Un secreto incorrecto fue rechazado y la cuenta de servicio carecía de roles funcionales y administrativos. Cada importación generó un secreto propio.

## Contrato JWT

El issuer local es `http://127.0.0.1:8083/realms/llegoya`. El access token contiene `typ=Bearer`, `azp` con el cliente autorizado, `aud` con la audiencia y `realm_access.roles` con los roles del perfil. La vigencia efectiva se configura en **Realm settings → Tokens** y puede tener un ajuste por cliente. `verify-oidc.mjs` informa la vigencia restante observada. Los clientes técnicos solicitan otro access token al entrar en la ventana de vencimiento del proveedor OAuth2.

[Implementación T12](../../docs/SEGURIDAD_JWT_T12.md) · [Importación de realms](https://www.keycloak.org/server/importExport) · [Aviso de seguridad de la JVM](https://www.keycloak.org/2026/11/java4shell-vulnerability-cve-2026-114938).
