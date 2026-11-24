# T44 – Documentación de APIs Externas y Supuestos

**Objetivo**: Proveer una documentación exhaustiva, audit‑ready y reproducible de todas las APIs externas realmente utilizadas por el backend del Grupo 75 (Nominatim, OSRM y Open‑Meteo), incluyendo límites de uso, gestión de fallas, criterios climáticos y fuentes de datos geográficos.

---

## 1. Índice
1. [Resumen Ejecutivo](#resumen-ejecutivo)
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

## 2. Resumen Ejecutivo <a name="resumen-ejecutivo"></a>
- **Alcance**: Documentar las tres integraciones externas que forman parte del flujo de planificación: `NominatimClient`, `OsrmClient` y `OpenMeteoClient`.
- **Auditoría**: Cada endpoint está descrito con URL, método HTTP, parámetros, encabezados, timeouts (2 s / 5 s) y códigos de error de negocio (422 y 503). Se incluyen los test unitarios que ejercen los fixtures JSON inline.
- **Mantenimiento**: Los mocks están definidos dentro de los tests JUnit (`NominatimClientTest`, `OsrmClientTest`, `OpenMeteoClientTest`, `OpenMeteoTransportTest`). No se necesita carpeta de recursos externa.

---

## 3. Catálogo de APIs Externas <a name="catalogo-de-apis-externas"></a>
| # | API | Propósito | Proveedor | URL Base | Tipo de Autenticación |
|---|-----|-----------|-----------|----------|-----------------------|
| 1 | **Geocodificación** | Convertir dirección ↔ coordenadas | Nominatim (OSMF) | `https://nominatim.openstreetmap.org` (configurable) | Ninguna (público) |
| 2 | **Rutas** | Calcular ruta óptima entre waypoints | OSRM (FOSSGIS demo) | `https://router.project-osrm.org` (configurable) | Ninguna (público) |
| 3 | **Clima** | Obtener pronóstico y variables atmosféricas | Open‑Meteo | `https://api.open-meteo.com` (configurable) | Ninguna (público) |

> **Nota**: Los endpoints son públicos; se recomienda respetar las cuotas de uso de cada proveedor (ver sección 5).

---

## 4. Detalles de Endpoints <a name="detalles-de-endpoints"></a>
### 4.1. `NominatimClient` – Búsqueda de dirección
- **URL**: `GET https://nominatim.openstreetmap.org/search`
- **Parámetros obligatorios**:
  - `q` (string, UTF‑8): texto a geocodificar.
  - `format=jsonv2`
  - `limit=1`
  - `countrycodes` (obligatorio, por defecto `ar`).
- **Cabeceras**:
  - `User-Agent` (valor configurable en `application.properties` → `nominatim.userAgent`).
  - `Accept-Language: es,en;q=0.8`.
- **Timeouts**: conexión 2 s, lectura 5 s (configurados en `RestTemplate`).
- **Códigos de error de negocio**:
  - `422 GEOCODIFICACION_FALLIDA` → respuesta JSON vacía (`[]`).
  - `503 SERVICIO_REMOTO_NO_DISPONIBLE` → cualquier código distinto de 200, timeout, cuerpo nulo o JSON inválido.
- **Ejemplo de respuesta exitosa**:
```json
[{ "place_id": 12345, "lat": "-34.6037", "lon": "-58.3816", "display_name": "Buenos Aires, Argentina" }]
```

### 4.2. `OsrmClient` – Cálculo de ruta
- **URL**: `GET https://router.project-osrm.org/trip/v1/driving/{lon1,lat1};{lon2,lat2};…`
- **Parámetros de query**:
  - `roundtrip=false`
  - `source=first`
  - `destination=any`
  - `overview=false`
- **Orden**: Los resultados se devuelven ordenados por `waypoint_index` tal como fueron solicitados.
- **Tratamiento de `legs`**:
  - El campo `legs` es opcional; si está presente, el número de `legs` debe ser `waypoints.size() - 1`.
  - Cuando `legs` falta, la respuesta sigue siendo válida y solo se reportan `distance` y `duration` totales.
- **Timeout**: 5 s de lectura.
- **Código de error**:
  - `503 SERVICIO_REMOTO_NO_DISPONIBLE` para cualquier respuesta no 200, timeout o payload incompleto.
- **Ejemplo de payload**:
```json
{
  "code": "Ok",
  "trips": [{ "distance": 12000, "duration": 900 }],
  "waypoints": [{"waypoint_index":0},{"waypoint_index":1}]
}
```

### 4.3. `OpenMeteoClient` – Pronóstico atmosférico
- **URL**: `GET https://api.open-meteo.com/v1/forecast`
- **Parámetros obligatorios**:
  - `latitude`
  - `longitude`
  - `hourly=precipitation,wind_gusts_10m,visibility,weather_code`
  - `start_hour` (ISO‑8601, zona GMT)
  - `end_hour` (ISO‑8601, zona GMT)
  - `timezone=GMT`
- **Unidades**: Métrico (mm para precipitación, km/h para viento, metros para visibilidad).
- **Timeout**: 5 s.
- **Códigos de error de negocio**:
  - `422 CLIMA_ADVERSO` → algún valor supera los umbrales críticos (ver sección 5).
  - `503 SERVICIO_REMOTO_NO_DISPONIBLE` → error HTTP, timeout o payload incompleto.
- **Ejemplo de respuesta**:
```json
{
  "hourly": {
    "precipitation": [0,22.5,0],
    "wind_gusts_10m": [15,80,20],
    "visibility": [10000,150,5000],
    "weather_code": [0,96,0]
  }
}
```
---

## 5. Criterios Climáticos (RN02) <a name="criterios-climaticos"></a>
| Variable | Umbral crítico | Acción del backend |
|----------|----------------|--------------------|
| `precipitation` (mm/h) | `≥ 20.0` | lanzar excepción `422 CLIMA_ADVERSO` y registrar audit `clima_adverso` |
| `wind_gusts_10m` (km/h) | `≥ 70.0` | lanzar excepción `422 CLIMA_ADVERSO` |
| `visibility` (m) | `< 200.0` | lanzar excepción `422 CLIMA_ADVERSO` |
| `weather_code` | `96` o `99` | lanzar excepción `422 CLIMA_ADVERSO` |

El servicio evalúa **cada hora** dentro del intervalo de la ruta. Si **alguna** hora supera cualquiera de los umbrales, la planificación aborta con código 422.

---

## 6. Manejo de Límite de Uso (Rate Limits) <a name="manejo-de-limite-de-uso"></a>
Los proveedores imponen sus propias cuotas; la aplicación **no** implementa un rate‑limiter interno.
- **Nominatim (OSMF)**: 1 request / second por IP (política pública).
- **OSRM (FOSSGIS demo)**: 1 request / second (límites de la demo pública).
- **Open‑Meteo**: límites gratuitos (≈ 10 requests / min, 100 requests / día) según su documentación pública.
> La aplicación respeta estas cuotas enviando peticiones únicamente cuando la lógica de negocio lo requiere; no hay reintentos automáticos ni back‑off.
---

## 7. Gestión de Fallas y Estrategias de Resiliencia <a name="gestion-de-fallas"></a>
| Tipo de falla | Síntoma | Acción automática | Código HTTP |
|---------------|---------|-------------------|-------------|
| **Timeout (>5 s)** | Request colgado | Cancelar y registrar `timeout` → devolver `503 SERVICIO_REMOTO_NO_DISPONIBLE` | 503 |
| **HTTP 5xx** | Servicio externo no disponible | No reintentar (fallo crítico) → devolver `503 SERVICIO_REMOTO_NO_DISPONIBLE` | 503 |
| **Respuesta inválida / payload incompleto** | JSON mal formado o campos faltantes | Registrar `invalid_response` → devolver `503 SERVICIO_REMOTO_NO_DISPONIBLE` | 503 |
| **Geocodificación sin resultados** | `[]` | Devolver `422 GEOCODIFICACION_FALLIDA` | 422 |
| **Clima adverso** | Umbrales RN02 superados | Devolver `422 CLIMA_ADVERSO` | 422 |

**Secuencia real** (`PlanificacionService`):
1. Geocodificación → si falla, aborta.
2. Cálculo de ruta → si falla, aborta.
3. Validación climática → si falla, aborta.
4. Sólo después de los tres pasos exitosos se abre la transacción `@Transactional` en `PlanificacionPersistencia.crear(...)`.
---

## 8. Fuentes de Datos Geográficos <a name="fuentes-geograficas"></a>
| Fuente | Tipo de dato | Operador | Licencia |
|--------|--------------|----------|----------|
| OpenStreetMap (OSMF) | Mapas vectoriales y POI | Comunidad OSM | ODbL |
| Nominatim (OSMF) | Geocodificación | Comunidad OSM | ODbL |
| OSRM (demo) | Cálculo de rutas | FOSSGIS | ODbL |
| Open‑Meteo | Variables atmosféricas | Open‑Meteo Ltd. | CC BY 4.0 |
---

## 9. Ejemplos Reproducibles con Mocks <a name="ejemplos-con-mocks"></a>
Los tests unitarios cargan fixtures JSON **inline** mediante `WireMock` (configuración en `WireMockConfig.java`). Los archivos relevantes son:
| Cliente | Test | Fixture JSON inline |
|--------|------|----------------------|
| `NominatimClient` | `NominatimClientTest` | `success.json` (respuesta con un waypoint) y `empty.json` (respuesta vacía) |
| `OsrmClient` | `OsrmClientTest` | `trip_success.json` (ruta válida) y `trip_error.json` (payload sin `trips` o status 502) |
| `OpenMeteoClient` | `OpenMeteoClientTest` | `extreme.json` (valores que superan RN02) y `normal.json` (valores dentro de rango) |
| `OpenMeteoClient` | `OpenMeteoTransportTest` | Servidor HTTP local que devuelve los mismos JSON inline |

**Cómo ejecutar los tests** (desde la raíz del proyecto):
```bash
./mvnw test -pl entregas-service -am \
  -Dtest=NominatimClientTest,OsrmClientTest,OpenMeteoClientTest,OpenMeteoTransportTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```
Los resultados incluyen verificaciones de los códigos de error 422 y 503.
---

## 10. Registro de Decisiones (Decision Log) <a name="decision-log"></a>
| Fecha | Decisión | Rationale | Stakeholder |
|------|----------|-----------|-------------|
| 2026‑10‑12 | Adoptar Nominatim, OSRM y Open‑Meteo como proveedores | Son servicios públicos sin credenciales, alineados con arquitectura. | Arquitecto Backend |
| 2026‑10‑15 | Definir umbrales críticos RN02 | Cumplir con requisitos de bloqueo por clima extremo. | PO – Producto |
| 2026‑10‑18 | Usar fixtures JSON inline en tests (WireMock) | Facilitar auditoría y reproducibilidad sin archivos externos. | Equipo de QA |
| 2026‑10‑20 | Documentar política de timeout y abort de transacción | Garantizar que fallas externas impidan escrituras. | Equipo de Desarrollo |
---

## 11. Checklist de Auditoría <a name="checklist"></a>
- [ ] **Catálogo de APIs** incluye Nominatim, OSRM y Open‑Meteo con URL base, método, parámetros y encabezados correctos.
- [ ] **Endpoints** documentados con timeout (2 s / 5 s) y códigos de error de negocio (422, 503).
- [ ] **Criterios climáticos (RN02)** listados y enlazados a `OpenMeteoClient`.
- [ ] **Manejo de rate‑limits** describe solo las políticas externas de cada proveedor.
- [ ] **Gestión de fallas** refleja el comportamiento real del `PlanificacionService` (abort → no persistir).
- [ ] **Fuentes geográficas** coincide con los proveedores reales y sus licencias.
- [ ] **Mocks** están representados por los tests unitarios y sus fixtures inline.
- [ ] **Decision Log** contiene fechas, decisiones y responsables basados en código.
- [ ] **Checklist** se marcará cuando la evidencia (logs CI, resultados de tests) esté disponible.
- [ ] **Documentación** revisada y aprobada por Arquitecto Backend, QA y Seguridad.

---

*Este documento está versionado bajo `docs/api_externas/T44_Documentation.md` y se mantiene sincronizado con la rama `feature/t44-documentation`.*