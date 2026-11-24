# T12 — Seguridad JWT

Gateway aplica el catálogo de operaciones públicas antes de autenticar y vuelve a comprobar el rol funcional al autorizar. Los servicios comprueban su propia matriz para cada acceso directo. Todos los receptores usan Spring Security Resource Server, validan firmas RS256 con JWKS y exigen issuer exacto, expiración, vigencia según `nbf` cuando está presente y un perfil de acceso válido. Keycloak 26.8.2 emite `typ=Bearer` en el access token y un valor diferente en el ID token. Los roles se leen de `realm_access.roles`.

| Identidad | `azp` | `aud` | Roles reconocidos |
|---|---|---|---|
| Usuario web con Authorization Code y PKCE S256 | `llegoya-web` | `llegoya-api` | `OPERADOR_LOGISTICO`, `REPARTIDOR`, `ADMINISTRADOR` |
| Entregas con Client Credentials | `llegoya-interno` | `llegoya-api-interna` | `INTERNAL_SERVICE` |
| Pedidos con Client Credentials | `llegoya-pedidos` | `llegoya-api-interna` | `INTERNAL_SERVICE` |

El Gateway admite el perfil web. Los servicios admiten ambos perfiles y comprueban el cliente técnico autorizado en cada operación. Un JWT con ambas audiencias de la aplicación queda rechazado. Las tres APIs son stateless y autentican con el encabezado Authorization. Las solicitudes con transportes en URL o cabeceras Authorization múltiples se rechazan como `invalid_request`. Las APIs usan Bearer en clientes fuera del navegador o a través de un origen frontend controlado. El despliegue debe definir los orígenes CORS cuando sean necesarios.

## Matriz aplicada

Los verbos y recursos de negocio se rigen por la [matriz de T04](MATRIZ_Y_SEGURIDAD.md) y los [contratos internos](CONTRATOS_INTERNOS.md).

| Operaciones | Permiso |
|---|---|
| `GET /seguimiento/{token}` | Público |
| Alta, listado normal, edición, cancelación e historial de pedidos | Operador logístico |
| `GET /pedidos/{id}` | Operador; en acceso directo, también Entregas |
| `GET /pedidos?ids=...` | Directo a Pedidos; solo Entregas con `INTERNAL_SERVICE` |
| `PATCH /pedidos/{id}/{inicio-ruta,entrega,intento-fallido}` | Directo a Pedidos; solo Entregas |
| Altas, listados, edición y bajas de depósitos; disponibilidad y demás operaciones sobre vehículos | Operador logístico |
| `GET /depositos/{idDeposito}` | Operador; en acceso directo, también Pedidos |
| Alta y listado de entregas | Operador logístico |
| Detalle, ruta, paradas, detalle de parada y cierre de entrega | Operador o repartidor |
| Inicio de entrega | Repartidor |
| Confirmación y fallo de parada; cierre de entrega | Operador logístico o repartidor |

El rol administrativo no concede operaciones de negocio por sí solo. La autorización actual comprueba los roles por operación; no existe una asociación de una entrega con un repartidor individual ni una comprobación de asignación a nivel de recurso. Los comandos internos de Pedidos exigen `INTERNAL_SERVICE`, y el filtro también comprueba la identidad técnica permitida. Las superficies directas técnicas como Actuator, OpenAPI y Swagger quedan bajo denegación por defecto. Gateway devuelve 404 previo a JWT para recursos fuera del catálogo, incluidos estos endpoints y cualquier `GET /pedidos` con clave `ids`.

## Configuración

| Variable | Uso y valor local |
|---|---|
| `LLEGOYA_SECURITY_JWT_ISSUER` | Issuer canónico, `http://127.0.0.1:8083/realms/llegoya` |
| `LLEGOYA_SECURITY_JWT_JWKSETURI` | URL JWKS alcanzable por el receptor, por defecto el endpoint `/protocol/openid-connect/certs` del issuer |
| `LLEGOYA_SECURITY_JWT_FUNCTIONALAUDIENCE` | `llegoya-api` |
| `LLEGOYA_SECURITY_JWT_TECHNICALAUDIENCE` | `llegoya-api-interna` |
| `LLEGOYA_SECURITY_JWT_FUNCTIONALCLIENT` | `llegoya-web` |
| `LLEGOYA_SECURITY_JWT_ENTREGASCLIENT`, `LLEGOYA_SECURITY_JWT_PEDIDOSCLIENT` | `llegoya-interno`, `llegoya-pedidos` |
| `LLEGOYA_TOKEN_URI` | Endpoint de Client Credentials, por defecto `/protocol/openid-connect/token` del issuer |
| `LLEGOYA_ENTREGAS_CLIENT_SECRET`, `LLEGOYA_PEDIDOS_CLIENT_SECRET` | Secreto independiente de cada cuenta, provisto por el entorno |
| `PEDIDOS_BASE_URL`, `ENTREGAS_BASE_URL` | Origen interno del receptor, `http://127.0.0.1:8081` y `http://127.0.0.1:8082` |

Podés usar las propiedades Spring equivalentes mediante `llegoya.security.jwt.*`. Configurá JWKS y token endpoint por separado si el DNS de Docker difiere del hostname del issuer. La verificación obtiene las claves bajo demanda y rechaza tokens que no puede verificar. La vigencia viene del realm o de la configuración por cliente. Spring valida `exp` y `nbf` con su tolerancia de reloj estándar. Sin secreto técnico, el servicio puede arrancar y devuelve el error de disponibilidad al intentar una llamada interna. Usá HTTPS y un gestor de secretos fuera del entorno local.

## Llamadas y pruebas

Cada servicio expone un `TechnicalHttpClient` apuntado al otro. Usá `restClient()` para efectuar la operación y agregá explícitamente `X-Idempotency-Key` donde lo requiere T04. El cliente usa Client Credentials y un principal técnico estable. Obtiene otro token cuando el proveedor lo considera próximo a vencer, propaga `X-Correlation-Id` y verifica el origen antes de añadir el Bearer. El transporte no sigue redirecciones. Protegé la identidad técnica mediante configuración y políticas de red.

Después de [provisionar Keycloak](../infra/keycloak/README.md), obtené un access token mediante el flujo PKCE del cliente web y mantenelo localmente. Usá estas solicitudes para observar la autorización con los controladores de negocio disponibles.

```powershell
curl.exe -i http://127.0.0.1:8080/pedidos
curl.exe -i -H "Authorization: Bearer $driverAccessToken" http://127.0.0.1:8080/pedidos
curl.exe -i -H "Authorization: Bearer $operatorAccessToken" http://127.0.0.1:8080/pedidos
curl.exe -i "http://127.0.0.1:8080/pedidos?ids=1"
```

Los casos producen 401, 403, reenvío autorizado y 404, respectivamente. Los controladores de negocio están implementados en Pedidos y Entregas. La cabecera de correlación y el cuerpo coinciden en errores de seguridad. El contexto reactivo se propaga por solicitud y Servlet conserva su filtro MDC. El código de seguimiento se oculta en el path de error.

El reactor ejecuta las pruebas de matriz Servlet, routing Gateway, JWT con firma real y OAuth2 Client con un servidor de prueba. Para repetir la prueba con un Keycloak descartable, configurá `LLEGOYA_OIDC_ISSUER`, los dos secretos técnicos, `T12_REAL_FUNCTIONAL_TOKEN` y `T12_REAL_ID_TOKEN` del mismo login de operador. Ejecutá `./mvnw.cmd -pl llegoya-commons '-Dtest=KeycloakJwtIT#validatesRealFunctionalAndTechnicalTokensAndSeparatesBothDirections' test`. Los tokens de esa prueba son efímeros. Para comprobar la renovación con Keycloak en una instancia descartable, ajustá temporalmente el **Access Token Lifespan** de `llegoya-interno` a un valor menor que la ventana de renovación predeterminada de Spring Security (60 segundos). Ejecutá la misma orden con `'-Dtest=KeycloakJwtIT#renewsRealTokenAsItApproachesExpiry'` y restaurá el valor después. Este ajuste es solo para la prueba.

## Despliegue local

El Compose raíz publica el Gateway en `8080`; Pedidos y Entregas solo son accesibles desde la red privada de Compose. Keycloak y PostgreSQL se publican en loopback para administración local. Los valores de issuer, URLs técnicas y secretos de `.env.example` son exclusivamente de desarrollo; un despliegue fuera de ese entorno debe proporcionar sus propios nombres de host, HTTPS, orígenes CORS y gestión de secretos.

[Spring Security Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html) · [Spring Security OAuth2 Client](https://docs.spring.io/spring-security/reference/servlet/oauth2/client/index.html) · [Keycloak Server Administration](https://www.keycloak.org/docs/latest/server_admin/).
