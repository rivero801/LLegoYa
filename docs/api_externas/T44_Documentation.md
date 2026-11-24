# T44 – Documentación de APIs Externas y Supuestos

**Objetivo**: documentar de forma verificable las tres APIs externas utilizadas por el backend del Grupo 75 en el flujo de planificación —Nominatim, OSRM y Open-Meteo—, incluyendo configuración, contratos HTTP, timeouts, criterios climáticos (RN02), límites de uso, manejo de fallas, fuentes de datos y la forma de reproducir las pruebas sin acceder a los proveedores reales.

> **Alcance de esta revisión**: el documento se contrastó contra el código de `entregas-service` y sus tests. Las referencias a archivos son relativas a la raíz del repositorio.

## Índice

1. [Resumen Ejecutivo y Supuestos](#resumen-ejecutivo)
2. [Catálogo de APIs Externas](#catalogo-de-apis-externas)
3. [Detalles de Endpoints](#detalles-de-endpoints)
4. [Criterios Climáticos (RN02)](#criterios-climaticos)
5. [Manejo de Límite de Uso (Rate Limits)](#manejo-de-limite-de-uso)
6. [Gestión de Fallas y Estrategias de Resiliencia](#gestion-de-fallas)
7. [Fuentes de Datos Geográficos](#fuentes-geograficas)
8. [Ejemplos Reproducibles con Mocks](#ejemplos-con-mocks)
9. [Registro de Decisiones (Decision Log)](#decision-log)
10. [Checklist de Auditoría](#checklist)

---

## 1. Resumen Ejecutivo y Supuestos <a name="resumen-ejecutivo"></a>

### 1.1. Alcance

El flujo de planificación usa exactamente tres integraciones externas:

| Cliente | Puerto | Implementación | Uso en el flujo |
|---|---|---|---|
| `NominatimClient` | `Geocodificador` | `entregas-service/.../geocoding/NominatimClient.java` | Obtener coordenadas de direcciones que no las traen |
| `OsrmClient` | `Ruteador` | `entregas-service/.../routing/OsrmClient.java` | Calcular orden de visita, distancia y duración |
| `OpenMeteoClient` | `ConsultorClima` | `entregas-service/.../meteo/OpenMeteoClient.java` | Obtener el pronóstico horario para evaluar RN02 |

No se usan Google Maps, OpenWeatherMap ni otras APIs. La documentación no describe integraciones que no estén implementadas.

### 1.2. Supuestos operativos

| # | Supuesto | Detalle | Evidencia |
|---|---|---|---|
| S1 | Nominatim está **deshabilitado por defecto** | `llegoya.nominatim.enabled=false` y `base-url` vacío. Si se habilita, debe configurarse una instancia autorizada. | `entregas-service/src/main/resources/application.properties:30-31` |
| S2 | El host público de OSMF está **bloqueado** | `NominatimProperties` rechaza `nominatim.openstreetmap.org` porque las direcciones son datos personales. | `geocoding/NominatimProperties.java:19,60-61` |
| S3 | OSRM y Open-Meteo usan endpoints públicos por defecto, reemplazables | `OSRM_BASE_URL` y `OPEN_METEO_BASE_URL` permiten apuntar a una instancia propia o a un stub. | `application.properties:39,44` |
| S4 | Ninguna API requiere token ni API key | El cliente de Nominatim envía un `User-Agent` identificatorio; las tres APIs son públicas. | `NominatimConfiguration.java:25` |
| S5 | No hay rate-limiter interno, reintentos ni back-off | La aplicación solo aplica las políticas de cada proveedor. | `NominatimClient`, `OsrmClient`, `OpenMeteoClient`; sección 5 |
| S6 | El clima se evalúa en **cada punto único** | Se consulta el depósito y cada destino distinto, con la misma ventana igual a la duración de la ruta. | `service/PlanificacionService.java:43-48` |
| S7 | Una falla externa impide la escritura | La transacción recién comienza en `PlanificacionPersistencia.crear(...)`, después de geocodificar, rutear y validar clima. | `service/PlanificacionService.java:36-51`; `service/PlanificacionPersistencia.java:39-40` |
| S8 | Open-Meteo entrega pronóstico horario, no interpolado | Se usan agregados horarios e instantáneas; el cliente no interpola valores ni códigos WMO. | `meteo/OpenMeteoClient.java`; `meteo/HoraClima.java` |
| S9 | El pronóstico se limita a 16 días | Una ventana mayor, o que exceda el horizonte UTC disponible, se informa como 503. | `meteo/OpenMeteoClient.java:46,115,128` |
| S10 | La dirección no se registra en errores | Los mensajes de falla de Nominatim no incluyen la consulta ni el cuerpo del proveedor. | `geocoding/NominatimClient.java` |

### 1.3. Fuera de alcance

- Geocodificación inversa (coordenadas → dirección): el cliente solo implementa `GET /search`.
- Renderizado de mapas, cálculo de tráfico en tiempo real o histórico climático.
- Reintentos automáticos, caché de respuestas o fallback a datos locales.

---

## 2. Catálogo de APIs Externas <a name="catalogo-de-apis-externas"></a>

| # | API | Propósito | Proveedor / instancia | URL base | Autenticación |
|---|---|---|---|---|---|
| 1 | **Geocodificación** | Dirección → coordenadas | Nominatim (instancia autorizada; OSMF público bloqueado) | `llegoya.nominatim.base-url` (sin valor por defecto; `enabled=false`) | Ninguna; `User-Agent` obligatorio |
| 2 | **Rutas** | Orden de visita, distancia y duración | OSRM Trip (servidor de demostración de FOSSGIS) | `llegoya.osrm.base-url` → `https://router.project-osrm.org` | Ninguna (público) |
| 3 | **Clima** | Pronóstico horario para RN02 | Open-Meteo | `llegoya.openmeteo.base-url` → `https://api.open-meteo.com` | Ninguna (público) |

Configuración por variables de entorno:

| Variable | Default | Uso |
|---|---|---|
| `NOMINATIM_ENABLED` | `false` | Habilita el cliente de geocodificación |
| `NOMINATIM_BASE_URL` | vacío | Base de la instancia autorizada |
| `OSRM_BASE_URL` | `https://router.project-osrm.org` | Base de OSRM |
| `OPEN_METEO_BASE_URL` | `https://api.open-meteo.com` | Base de Open-Meteo |

> **Nota**: los endpoints públicos de OSRM y Open-Meteo son adecuados para desarrollo/demostración. Para producción deben evaluarse las políticas de uso y, si corresponde, una instancia propia o un plan comercial.

---

## 3. Detalles de Endpoints <a name="detalles-de-endpoints"></a>

### 3.1. `NominatimClient` – Geocodificación directa

#### Configuración

| Propiedad | Default | Descripción |
|---|---|---|
| `llegoya.nominatim.enabled` | `false` | Si es `false`, el cliente responde 503 sin llamar al proveedor |
| `llegoya.nominatim.base-url` | vacío | Base de la instancia autorizada; admite prefijo de path |
| `llegoya.nominatim.connect-timeout` | `2s` | Timeout de conexión |
| `llegoya.nominatim.read-timeout` | `5s` | Timeout de lectura |
| `llegoya.nominatim.country-code` | `ar` | Código ISO 3166-1 alpha-2 enviado en `countrycodes` |
| `llegoya.nominatim.user-agent` | `LlegoYa-Grupo75/1.0 (+https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75)` | Identificación de la aplicación |
| `llegoya.nominatim.accept-language` | `es-AR,es;q=0.9` | Idioma preferido de la respuesta |

#### Request

- **Método y URL**: `GET {base-url}/search`
- **Query parameters**:

| Parámetro | Valor | Observación |
|---|---|---|
| `q` | `"{calle} {altura}, {ciudad}, {provincia}"` | UTF-8; espacios codificados como `%20` |
| `format` | `jsonv2` | Formato de respuesta |
| `limit` | `1` | Solo se usa el primer resultado |
| `countrycodes` | `{country-code}` | Siempre se envía; default `ar` |

- **Cabeceras**:
  - `User-Agent`: valor de `llegoya.nominatim.user-agent`.
  - `Accept-Language`: valor de `llegoya.nominatim.accept-language`.
- **No se envía** `addressdetails`.
- **Timeouts**: conexión 2 s, lectura 5 s.
- **Redirecciones**: no se siguen (`HttpClient.Redirect.NEVER`); un 3xx se trata como 503.

Ejemplo de request (con prefijo de instancia):

```http
GET {base-url}/search?q=Av.%20Col%C3%B3n%201234%2C%20C%C3%B3rdoba%2C%20C%C3%B3rdoba&format=jsonv2&limit=1&countrycodes=ar
User-Agent: LlegoYa-Grupo75/1.0 (+https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75)
Accept-Language: es-AR,es;q=0.9
```

#### Respuesta

Solo se usan `lat` y `lon` del primer elemento; se parsean como `double` y se validan los rangos WGS84.

```json
[
  {
    "place_id": 12345,
    "lat": "-34.6037",
    "lon": "-58.3816",
    "display_name": "Buenos Aires, Argentina"
  }
]
```

#### Errores y validaciones

| Situación | Resultado |
|---|---|
| Dirección incompleta (calle, altura ≥ 1, ciudad o provincia faltantes) | `422 GEOCODIFICACION_FALLIDA`, sin llamar al proveedor |
| Respuesta `[]` | `422 GEOCODIFICACION_FALLIDA` |
| Respuesta `null`, `[null]` o primer elemento nulo | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `lat`/`lon` ausentes, vacíos, no numéricos o fuera de rango | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| HTTP 4xx/5xx, 3xx o redirección | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Timeout, error de red o JSON mal formado | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `enabled=false` | `503 SERVICIO_REMOTO_NO_DISPONIBLE`, sin llamada remota |

> La consulta y el cuerpo del proveedor no se incluyen en los mensajes de error porque una dirección es un dato personal.

---

### 3.2. `OsrmClient` – Cálculo de ruta

#### Configuración

| Propiedad | Default | Descripción |
|---|---|---|
| `llegoya.osrm.base-url` | `https://router.project-osrm.org` | Base de OSRM |
| `llegoya.osrm.connect-timeout` | `2s` | Timeout de conexión |
| `llegoya.osrm.read-timeout` | `5s` | Timeout de lectura |

#### Request

- **Método y URL**: `GET {base-url}/trip/v1/driving/{lon1},{lat1};{lon2},{lat2};...`
- **Query parameters**:

| Parámetro | Valor | Observación |
|---|---|---|
| `roundtrip` | `false` | Ruta abierta: no exige volver al origen |
| `source` | `first` | El primer punto es el depósito |
| `destination` | `any` | OSRM elige el destino final |
| `overview` | `false` | No se solicita geometría |

- **Timeouts**: conexión 2 s, lectura 5 s.
- **Redirecciones**: no se siguen; un 3xx se trata como 503.

Ejemplo:

```http
GET {base-url}/trip/v1/driving/-64.1982,-31.4125;-64.2345,-31.3662;-64.1888,-31.4201?roundtrip=false&source=first&destination=any&overview=false
```

#### Respuesta y semántica de `waypoint_index`

El cliente exige:

| Campo | Regla |
|---|---|
| `code` | Debe ser `"Ok"` |
| `trips` | Exactamente un elemento |
| `trips[0].distance` | Metros; número finito ≥ 0 |
| `trips[0].duration` | Segundos; número finito ≥ 0 |
| `waypoints` | Exactamente `destinos + 1` elementos |
| `waypoints[0].waypoint_index` | Debe ser `0` (el origen) |
| `waypoints[i].waypoint_index` | Los índices de los destinos deben ser exactamente `1..N`, sin repetidos |
| `legs` | Opcional. Si está presente, debe haber un tramo válido por destino |

**Orden de visita**: el cliente **no** devuelve los destinos en el orden solicitado. Ordena los waypoints por `waypoint_index` y devuelve `ordenDestinos`, una permutación de los índices originales que representa el orden de visita.

Ejemplo: con origen y dos destinos, si OSRM responde `waypoints=[0,2,1]`, el resultado es `ordenDestinos=[1,0]`: primero se visita el destino original 1 y luego el destino original 0.

**Tramos (`legs`)**: si `legs` falta o es `null`, la ruta se acepta sin métricas por tramo (`tramos=[]`) y solo se reportan `distance` y `duration` totales. Si está presente, debe contener exactamente un tramo válido por destino, en el orden de visita.

```json
{
  "code": "Ok",
  "trips": [
    {
      "distance": 12500.5,
      "duration": 1430.2
    }
  ],
  "waypoints": [
    { "waypoint_index": 0 },
    { "waypoint_index": 2 },
    { "waypoint_index": 1 }
  ]
}
```

> No se usa la regla de `hint` ni se envían parámetros como `steps`. La ausencia de `legs` no invalida la ruta.

#### Errores

| Situación | Resultado |
|---|---|
| HTTP no 2xx, 3xx, timeout o error de red | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| JSON mal formado o cuerpo `null` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `code` distinto de `"Ok"` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `trips` ausente, vacío, con más de un elemento o con `null` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `waypoints` ausente, cantidad incorrecta o con `null` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Origen distinto de `waypoint_index=0` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Índices incompletos, repetidos o fuera de rango | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `distance` o `duration` negativas, no finitas o ausentes | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `legs` presente con cantidad o medidas inválidas | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |

---

### 3.3. `OpenMeteoClient` – Pronóstico atmosférico

#### Configuración

| Propiedad | Default | Descripción |
|---|---|---|
| `llegoya.openmeteo.base-url` | `https://api.open-meteo.com` | Base de Open-Meteo |
| `llegoya.openmeteo.connect-timeout` | `2s` | Timeout de conexión |
| `llegoya.openmeteo.read-timeout` | `5s` | Timeout de lectura |

#### Request

- **Método y URL**: `GET {base-url}/v1/forecast`
- **Query parameters**:

| Parámetro | Valor | Observación |
|---|---|---|
| `latitude` | Latitud del punto | WGS84 |
| `longitude` | Longitud del punto | WGS84 |
| `hourly` | `precipitation,wind_gusts_10m,visibility,weather_code` | Variables de RN02 |
| `start_hour` | `yyyy-MM-dd'T'HH:mm` | Hora UTC de inicio de la ventana |
| `end_hour` | `yyyy-MM-dd'T'HH:mm` | Hora UTC de fin de la ventana |
| `timezone` | `GMT` | Zona horaria de la consulta |
| `timeformat` | `unixtime` | `hourly.time` se devuelve en epoch seconds |
| `wind_speed_unit` | `kmh` | Ráfagas en km/h |
| `precipitation_unit` | `mm` | Precipitación en mm |

**Cálculo de la ventana**:

- `primera` = instante actual truncado a la hora.
- `ultima` = hora de llegada truncada a la hora; si la llegada cae exactamente en una hora, se usa esa hora; si no, se usa la hora siguiente.
- La ventana se expresa en UTC (`GMT`).
- Si la duración supera 16 días, o la ventana excede el horizonte disponible, se responde 503.
- Para una ruta de duración cero se usa una ventana positiva mínima de 1 ms.

Ejemplo para salida 09:11 UTC y llegada 09:40 UTC: `start_hour=2026-11-23T09:00`, `end_hour=2026-11-23T10:00`.

```http
GET {base-url}/v1/forecast?latitude=-31.4&longitude=-64.18&hourly=precipitation,wind_gusts_10m,visibility,weather_code&start_hour=2026-11-23T09:00&end_hour=2026-11-23T10:00&timezone=GMT&timeformat=unixtime&wind_speed_unit=kmh&precipitation_unit=mm
```

#### Respuesta

La respuesta debe incluir `hourly_units` y `hourly.time`; no alcanza con los cuatro arrays de variables.

```json
{
  "hourly_units": {
    "time": "unixtime",
    "precipitation": "mm",
    "wind_gusts_10m": "km/h",
    "visibility": "m",
    "weather_code": "wmo code"
  },
  "hourly": {
    "time": [1795424400, 1795428000],
    "precipitation": [0.0, 25.0],
    "wind_gusts_10m": [10.0, 75.0],
    "visibility": [1000.0, 100.0],
    "weather_code": [3, 96]
  }
}
```

Los valores de `time` son epoch seconds (09:00 y 10:00 UTC en el ejemplo).

#### Validaciones

| Regla | Resultado si falla |
|---|---|
| `hourly` y `hourly_units` presentes | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| `time`, `precipitation`, `wind_gusts_10m`, `visibility` y `weather_code` presentes | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Cantidad de muestras = horas entre `start_hour` y `end_hour` + 1 | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Todos los arrays tienen la misma cantidad de elementos | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Horas consecutivas, sin duplicados ni huecos, primera = `start_hour`, última = `end_hour` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Unidades exactas: `time=unixtime`, `precipitation=mm`, `wind_gusts_10m=km/h`, `visibility=m`, `weather_code=wmo code` | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Valores numéricos finitos y ≥ 0; códigos WMO enteros dentro del conjunto válido | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| HTTP no 2xx, 3xx, timeout, error de red, JSON mal formado o campo duplicado | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| Pronóstico válido con algún valor que supera RN02 | `422 CLIMA_ADVERSO` (lo genera `ClimaService`, no el cliente) |

El conjunto de códigos WMO aceptado por el cliente es `0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 97, 99`. Solo `96` y `99` bloquean la planificación; `97` es válido pero no supera RN02.

> **Importante**: `OpenMeteoClient` solo produce errores de disponibilidad (503). El 422 `CLIMA_ADVERSO` se produce después, cuando `ReglasClima` evalúa un pronóstico válido y `ClimaService.verificarApto(...)` lo rechaza.

---

## 4. Criterios Climáticos (RN02) <a name="criterios-climaticos"></a>

### 4.1. Umbrales

| Variable | Unidad | Umbral crítico | Acción |
|---|---|---|---|
| `precipitation` | mm/h | `≥ 20.0` | `422 CLIMA_ADVERSO` |
| `wind_gusts_10m` | km/h | `≥ 70.0` | `422 CLIMA_ADVERSO` |
| `visibility` | m | `< 200.0` | `422 CLIMA_ADVERSO` |
| `weather_code` | WMO | `96` o `99` (tormenta con granizo) | `422 CLIMA_ADVERSO` |

Las constantes están en `meteo/ReglasClima.java:20-23`. `ClimaService.verificarApto(...)` convierte una evaluación no apta en `UnprocessableEntityException` con código `CLIMA_ADVERSO`. No se emiten eventos de auditoría de dominio; solo se registra el error HTTP genérico en `GlobalExceptionHandler`.

### 4.2. Cómo se evalúa la ventana

La planificación evalúa el clima en el depósito y en cada destino distinto, usando la duración total de la ruta como ventana (`PlanificacionService:43-48`). Para cada punto, `OpenMeteoClient` devuelve muestras horarias y `ReglasClima` aplica esta semántica:

- **Precipitación y ráfagas**: son agregados horarios. Se evalúa la muestra cuya hora **termina después de la salida** (`evaluarHoraPrecedente`), incluida la muestra de cierre posterior a la llegada. La muestra anterior a la salida no se usa para estas variables.
- **Visibilidad y `weather_code`**: son instantáneas. Se evalúan las muestras dentro de la ventana y también las muestras adyacentes inmediatamente anteriores a la salida o posteriores a la llegada (`instantaneaAdyacente`). Es una regla conservadora: un fenómeno puntual justo fuera del recorrido puede bloquear la planificación.
- No se interpolan valores ni códigos WMO.

**Caso 09:11–09:40 UTC** (usado en `OpenMeteoTransportTest`):

| Muestra | 09:00 | 10:00 |
|---|---|---|
| Precipitación / ráfagas | No se evalúa: es anterior a la salida | Se evalúa: agregado que termina a las 10:00 |
| Visibilidad / `weather_code` | Se evalúa: instantánea adyacente anterior | Se evalúa: instantánea adyacente posterior |

Con la respuesta del ejemplo anterior (25 mm/h a las 10:00), la planificación se rechaza con 422. Si el código WMO 96 aparece a las 09:00 o a las 10:00, también se rechaza con el mensaje de “granizo en la muestra horaria adyacente”.

### 4.3. Diferencia entre 422 y 503

| Situación | Código | Origen |
|---|---|---|
| Pronóstico completo y válido, pero supera un umbral RN02 | `422 CLIMA_ADVERSO` | `ClimaService` / `ReglasClima` |
| Cobertura insuficiente, datos inválidos, unidades incorrectas, timeout o HTTP no exitoso | `503 SERVICIO_REMOTO_NO_DISPONIBLE` | `OpenMeteoClient` / `ClimaService` |

---

## 5. Manejo de Límite de Uso (Rate Limits) <a name="manejo-de-limite-de-uso"></a>

La aplicación **no** implementa un rate-limiter interno, ni reintentos automáticos, ni back-off. Envía una petición solo cuando la lógica de negocio la necesita y depende de las políticas de cada proveedor.

| API | Política aplicable | Fuente |
|---|---|---|
| **Nominatim** | 1 solicitud/s para el **tráfico agregado de la aplicación** sobre la instancia pública de OSMF | [Política de uso de Nominatim](https://operations.osmfoundation.org/policies/nominatim/) |
| **OSRM (demo FOSSGIS)** | 1 solicitud/s para el servidor de demostración | [Servidor OSRM de FOSSGIS](https://routing.openstreetmap.de/) |
| **Open-Meteo (free)** | 600 solicitudes/min, 5.000/hora y 10.000/día; solo uso no comercial | [Términos de Open-Meteo](https://open-meteo.com/en/terms) |

> Open-Meteo también publica un límite mensual de 300.000 llamadas para el acceso gratuito. Si el volumen de planificaciones lo requiere, debe evaluarse un plan comercial o una instancia propia.

**Impacto del flujo**:

- 1 llamada a OSRM por planificación.
- 1 llamada a Nominatim por cada dirección sin latitud/longitud completas (depósito y destinos).
- 1 llamada a Open-Meteo por cada punto único (depósito + destinos distintos).

No hay cola ni límite interno; un lote grande puede alcanzar las cuotas del proveedor. La aplicación no reintenta: el primer rechazo por cuota o error 5xx se traduce en 503.

---

## 6. Gestión de Fallas y Estrategias de Resiliencia <a name="gestion-de-fallas"></a>

| Tipo de falla | Síntoma | Acción automática | Código HTTP |
|---|---|---|---|
| **Timeout** | Conexión o lectura supera 2 s / 5 s | Cancelar la petición y propagar la indisponibilidad | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| **HTTP 3xx, 4xx o 5xx** | Redirección, error del cliente o del servidor | No reintentar; no seguir redirecciones | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| **Respuesta inválida o incompleta** | JSON mal formado, campos faltantes, unidades incorrectas | Descartar la respuesta | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |
| **Geocodificación sin resultados** | `[]` | Informar dirección no geocodificable | `422 GEOCODIFICACION_FALLIDA` |
| **Clima adverso** | Umbrales RN02 superados | Abortar la planificación | `422 CLIMA_ADVERSO` |
| **Proveedor deshabilitado** | `llegoya.nominatim.enabled=false` | No llamar al proveedor | `503 SERVICIO_REMOTO_NO_DISPONIBLE` |

No hay reintentos, fallback a caché ni datos de contingencia. Una falla externa crítica impide la escritura.

### 6.1. Secuencia real de `PlanificacionService`

1. Validación de la solicitud, el vehículo y la capacidad (`PlanificacionValidacionService`).
2. **Geocodificación de coordenadas faltantes**: si la dirección ya trae latitud y longitud, no se llama a Nominatim. Se resuelve el depósito y cada destino.
3. **Cálculo de ruta** con OSRM: orden de visita, distancia y duración.
4. **Validación climática** del depósito y de cada destino distinto, con la duración de la ruta como ventana.
5. **Persistencia transaccional**: recién aquí se invoca `PlanificacionPersistencia.crear(...)`, anotado con `@Transactional`.

Si falla cualquiera de los pasos 1 a 4, no se abre la transacción y no se escribe en la base.

### 6.2. Respuesta HTTP y logging

- `GlobalExceptionHandler` traduce las excepciones de negocio.
- Los **422** conservan el mensaje funcional (por ejemplo, “Clima adverso: …”).
- Los **503** devuelven un mensaje público genérico: “Un servicio necesario no está disponible temporalmente.”
- El handler registra `status`, tipo de excepción y `correlationId`; no registra la dirección ni el cuerpo del proveedor.
- No existen eventos de auditoría de dominio para fallas de clima ni de proveedores.

---

## 7. Fuentes de Datos Geográficos <a name="fuentes-geograficas"></a>

| Fuente | Tipo de dato | Operador | Licencia | Referencia |
|---|---|---|---|---|
| OpenStreetMap | Datos geográficos base | Comunidad OSM | ODbL | [Copyright de OpenStreetMap](https://www.openstreetmap.org/copyright) |
| Nominatim | Geocodificación | Instancia configurada por el despliegue (OSMF público bloqueado) | Datos ODbL; software GPL-3.0 | [Política de Nominatim](https://operations.osmfoundation.org/policies/nominatim/) |
| OSRM (demo) | Cálculo de rutas | FOSSGIS | Datos ODbL; software BSD-2-Clause | [Servidor OSRM de FOSSGIS](https://routing.openstreetmap.de/) |
| Open-Meteo | Variables atmosféricas | OpenMeteo GmbH | Datos CC BY 4.0; servidor AGPLv3 | [Licencia de Open-Meteo](https://open-meteo.com/en/license) |

No se declaran frecuencias de actualización porque no están documentadas en el código ni son necesarias para la planificación. El servidor de demostración de OSRM no debe usarse como infraestructura de producción.

**Atribución**: Open-Meteo exige atribución bajo CC BY 4.0. OpenStreetMap y los datos derivados exigen atribución bajo ODbL.

---

## 8. Ejemplos Reproducibles con Mocks <a name="ejemplos-con-mocks"></a>

Las pruebas no usan WireMock ni archivos JSON externos. Los payloads están definidos **inline** en los tests y se sirven con `MockRestServiceServer` o con un `HttpServer` local.

| Cliente | Test | Mecanismo | Cobertura principal |
|---|---|---|---|
| `NominatimClient` | `entregas-service/src/test/java/backend/llegoya/entregas/geocoding/NominatimClientTest.java` | `MockRestServiceServer`, JSON inline | Query UTF-8, `countrycodes`, cabeceras, 422, 503, 3xx/4xx/5xx, respuesta vacía, `null`, JSON inválido, proveedor deshabilitado |
| `OsrmClient` | `entregas-service/src/test/java/backend/llegoya/entregas/routing/OsrmClientTest.java` | `MockRestServiceServer`, JSON inline | Trip, orden por `waypoint_index`, `legs` opcional, 503, redirecciones, red, JSON inválido |
| `OpenMeteoClient` | `entregas-service/src/test/java/backend/llegoya/entregas/meteo/OpenMeteoClientTest.java` | `MockRestServiceServer`, JSON inline | Parámetros, ventana UTC, unidades, arrays, códigos WMO, reglas RN02, 503 |
| `OpenMeteoClient` (transporte) | `entregas-service/src/test/java/backend/llegoya/entregas/meteo/OpenMeteoTransportTest.java` | `com.sun.net.httpserver.HttpServer` local | Timeouts de cabeceras y cuerpo, redirecciones, credenciales, JSON duplicado, caso 09:11–09:40, 422/503 |

**Cómo ejecutar los tests** (desde la raíz del proyecto):

```bash
./mvnw test -pl entregas-service -am \
  -Dtest=NominatimClientTest,OsrmClientTest,OpenMeteoClientTest,OpenMeteoTransportTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

**Resultados esperados**:

- **Éxito**: Nominatim devuelve coordenadas válidas; OSRM devuelve una ruta y el orden de visita correcto; Open-Meteo devuelve una ventana completa con unidades válidas.
- **422**: Nominatim devuelve `[]` (`GEOCODIFICACION_FALLIDA`) o un pronóstico válido supera RN02 (`CLIMA_ADVERSO`).
- **503**: HTTP no exitoso, timeout, redirección, JSON mal formado, payload incompleto, unidades incorrectas o proveedor deshabilitado.

Al cierre de esta revisión, la ejecución de esos cuatro test dio **147 pruebas, 0 fallos** (11 + 17 + 103 + 16). Los tests no acceden a Internet.

---

## 9. Registro de Decisiones (Decision Log) <a name="decision-log"></a>

| Decisión | Fundamento | Evidencia verificable |
|---|---|---|
| Adoptar Nominatim, OSRM y Open-Meteo | Son servicios públicos sin credenciales y sus clientes están desacoplados por puertos (`Geocodificador`, `Ruteador`, `ConsultorClima`). | `geocoding/`, `routing/`, `meteo/`; `PlanificacionService.java:21-34` |
| Deshabilitar Nominatim por defecto y bloquear el host público | Las direcciones de entrega son datos personales; se exige una instancia autorizada. | `application.properties:30-31`; `NominatimProperties.java:19,60-61` |
| Usar una ruta abierta de OSRM | El recorrido empieza en el depósito y termina en cualquier destino; no se exige regreso. | `OsrmClient.java:40-48`; `OsrmClientTest.java:40-58` |
| Aplicar RN02 con umbrales estrictos | Bloquear lluvia ≥ 20 mm/h, ráfagas ≥ 70 km/h, visibilidad < 200 m y WMO 96/99. | `ReglasClima.java:20-23,67-101`; `ReglasClimaTest.java` |
| Validar el clima por punto y por ventana de ruta | El pronóstico es local; se consulta el depósito y cada destino con la duración del recorrido. | `PlanificacionService.java:43-48`; `OpenMeteoClient.java:101-180` |
| Fijar timeouts de 2 s / 5 s y no seguir redirecciones | Evitar peticiones colgadas y fugas de credenciales. | `NominatimConfiguration.java:17-30`; `OsrmConfiguration.java:15-23`; `OpenMeteoConfiguration.java:15-23` |
| No implementar reintentos ni fallback | Una falla externa debe impedir la escritura, no producir una planificación parcial. | `PlanificacionService.java:36-51`; `PlanificacionPersistencia.java:39-40` |
| Probar con payloads inline y servidores locales | Reproducibilidad sin acceso a los proveedores ni archivos externos. | `NominatimClientTest`, `OsrmClientTest`, `OpenMeteoClientTest`, `OpenMeteoTransportTest` |

---

## 10. Checklist de Auditoría <a name="checklist"></a>

- [x] **Catálogo de APIs** con Nominatim, OSRM y Open-Meteo, URL base configurable, método, parámetros y autenticación. Evidencia: sección 2; `application.properties:30-46`.
- [x] **Endpoints** documentados con timeouts de conexión/lectura (2 s / 5 s) y códigos de negocio 422/503. Evidencia: sección 3; tests de cada cliente.
- [x] **Criterios climáticos (RN02)** con umbrales y semántica de agregados/instantáneas, enlazados a `OpenMeteoClient` y `ReglasClima`. Evidencia: sección 4; `ReglasClima.java`.
- [x] **Manejo de rate-limits** limitado a las políticas de los proveedores, sin rate-limiter interno. Evidencia: sección 5.
- [x] **Gestión de fallas** refleja el flujo real: geocodificación de coordenadas faltantes, ruta, clima y persistencia transaccional posterior. Evidencia: sección 6; `PlanificacionService.java`.
- [x] **Fuentes geográficas** con operador, licencia y referencia oficial. Evidencia: sección 7.
- [x] **Mocks** representados por `MockRestServiceServer` y `HttpServer` local, con payloads inline; sin WireMock ni archivos externos. Evidencia: sección 8.
- [x] **Decision Log** con evidencia en código y tests. Evidencia: sección 9.
- [x] **Índice y encabezados** con numeración alineada (1–10). Evidencia: este documento.
- [ ] **Aprobación formal** por Arquitecto Backend, QA y Seguridad. Pendiente de la revisión del MR; este documento no se autoaprueba.

---

*Documento versionado en `docs/api_externas/T44_Documentation.md`. Se actualiza junto con los clientes y sus tests.*
