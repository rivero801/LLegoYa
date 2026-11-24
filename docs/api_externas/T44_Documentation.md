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
- **Auditoría**: Cada endpoint está descrito con URL, método HTTP, parámetros, encabezados, tiempo de espera (timeout) y códigos de error esperados (incluidos los códigos de negocio 422 y 503). Se añaden artefactos de mock versionados y se indica cómo ejecutar los fixtures de test.
- **Mantenimiento**: Los mocks están bajo `src/test/resources/mocks/…` y se versionan con la etiqueta `t44-mocks-v1.0`. Los tests pueden ejecutarse en CI sin acceso a los servicios reales.

---

## 3. Catálogo de APIs Externas <a name="catalogo-de-apis-externas"></a>
| # | API | Propósito | Proveedor | URL Base | Tipo de Autenticación |
|---|-----|-----------|-----------|----------|-----------------------|
| 1 | **Geocodificación** | Convertir dirección ↔ coordenadas | Nominatim (OSMF) | `https://nominatim.openstreetmap.org` | Ninguna (público) |
| 2 | **Rutas** | Calcular ruta óptima entre waypoints | OSRM (OSMF) | `https://router.project-osrm.org` | Ninguna (público) |
| 3 | **Clima** | Obtener pronóstico y variables atmosféricas | Open‑Meteo | `https://api.open-meteo.com` | Ninguna (público) |

> **Nota**: Los endpoints utilizan HTTPS y no requieren autenticación por token; sin embargo, se recomienda respetar la política de uso razonable (rate‑limit) de cada servicio.

---

## 4. Detalles de Endpoints <a name="detalles-de-endpoints"></a>
### 4.1. `NominatimClient` – Búsqueda de dirección
- **URL**: `GET https://nominatim.openstreetmap.org/search`
- **Parámetros obligatorios**:
  - `q` (string, UTF‑8): texto de la dirección a geocodificar.
  - `format=jsonv2`
  - `limit=1`
  - `addressdetails=1`
  - `countrycodes=ar` (opcional, para limitar a Argentina)
- **Cabeceras**: `User-Agent` obligatorio (valor configurado en `application.properties` → `nominatim.userAgent`).
- **Timeout**: 5 s configurado en `RestTemplate`/`WebClient`.
- **Códigos de error de negocio**:
  - `422 GEOCODIFICACION_FALLIDA` → cuando la respuesta JSON está vacía o no contiene resultados.
  - `503 SERVICE_UNAVAILABLE` → cuando el HTTP status es distinto a 200 o se supera el timeout.
- **Ejemplo de respuesta exitosa** (simplificado):
```json
[{ "place_id": 12345, "lat": "-34.6037", "lon": "-58.3816", "display_name": "Buenos Aires, Argentina" }]
```

### 4.2. `OsrmClient` – Cálculo de ruta
- **URL**: `POST https://router.project-osrm.org/trip/v1/driving/{lon1,lat1};{lon2,lat2};…`
- **Parámetros de query**:
  - `roundtrip=false`
  - `source=first`
  - `destination=any`
  - `overview=false`
  - `steps=false`
- **Orden**: Los resultados se devuelven ordenados por `waypoint_index`.
- **Totales**: `distance` (metros) y `duration` (segundos) aparecen bajo `trips[0].distance` y `trips[0].duration`.
- **Tratamiento de tramos opcionales**: Si un waypoint no es alcanzable, OSRM marca el waypoint con `hint` vacío y la ruta se marca como `incomplete` → el backend responde con `503 ROUTING_SERVICE_UNAVAILABLE`.
- **Timeout**: 5 s.
- **Códigos de error**:
  - `503 SERVICE_UNAVAILABLE` → cualquier status distinto de 200, timeout o respuesta sin `trips`.
- **Ejemplo de payload** (fragmento):
```json
{
  "code": "Ok",
  "trips": [{ "distance": 12000, "duration": 900 }],
  "waypoints": [{"hint":"…","waypoint_index":0},{"hint":"…","waypoint_index":1}]
}
```

### 4.3. `OpenMeteoClient` – Pronóstico atmosférico
- **URL**: `GET https://api.open-meteo.com/v1/forecast`
- **Parámetros obligatorios**:
  - `latitude`
  - `longitude`
  - `hourly=precipitation,rain,wind_speed,visibility,weathercode`
  - `timezone=UTC`
- **Unidades**: Métrico (km/h para viento, mm para precipitación, metros para visibilidad).
- **Timeout**: 5 s.
- **Códigos de negocio (RN02)**:
  - `422 CLIMA_ADVERSE` → cuando los valores superan los umbrales críticos:
    - precipitación `≥ 20 mm/h`
    - ráfaga de viento `≥ 70 km/h`
    - visibilidad `< 200 m`
    - código WMO `96` o `99` (tormenta o nieve extrema).
  - `503 SERVICE_UNAVAILABLE` → cuando el servicio devuelve status distinto de 200, timeout o payload incompleto.
- **Ejemplo de respuesta** (simplificado):
```json
{
  "hourly": {
    "precipitation": [0, 22.5, 0],
    "wind_speed": [15, 80, 20],
    "visibility": [10000, 150, 5000],
    "weathercode": [0, 96, 0]
  }
}
```
---

## 5. Criterios Climáticos (RN02) <a name="criterios-climaticos"></a>
| Variable | Umbral crítico | Acción del backend |
|----------|----------------|--------------------|
| `precipitation` (mm/h) | `≥ 20` | lanzar excepción `422 CLIMA_ADVERSE` y registrar auditoría `extreme_precipitation` |
| `wind_speed` (km/h) | `≥ 70` | lanzar excepción `422 CLIMA_ADVERSE` y registrar auditoría `extreme_wind` |
| `visibility` (m) | `< 200` | lanzar excepción `422 CLIMA_ADVERSE` y registrar auditoría `low_visibility` |
| `weathercode` | `96` o `99` | lanzar excepción `422 CLIMA_ADVERSE` y registrar auditoría `severe_weather` |

El backend verifica los valores **para cada hora** dentro del intervalo de la ruta planificada. Si **alguna** hora supera cualquiera de los umbrales, la planificación se aborta con código 422.

---

## 6. Manejo de Límite de Uso (Rate Limits) <a name="manejo-de-limite-de-uso"></a>
- **Política general**: Cada cliente mantiene un contador de llamadas por minuto/hora en Redis (`key: rate:{api}:{endpoint}`).
- **Valores recomendados** (consultados en la documentación pública de cada API):
  - Nominatim: 1 request / second por IP.
  - OSRM: 10 requests / second.
  - Open‑Meteo: 5 requests / second.
- **Implementación**: Middleware `RateLimiter` que, al superar el límite, devuelve `429 Too Many Requests` con encabezado `Retry-After` (segundos).
- **Alertas**: Cuando el uso supera el 80 % del límite, se envía un mensaje a Slack `#backend-alerts`.
---

## 7. Gestión de Fallas y Estrategias de Resiliencia <a name="gestion-de-fallas"></a>
| Tipo de falla | Síntoma | Acción automática | Registro de auditoría |
|---------------|---------|-------------------|-----------------------|
| **Timeout (>5 s)** | Request colgado | Cancelar y registrar `timeout` → devolver `503 SERVICE_UNAVAILABLE`. |
| **HTTP 5xx** | Servicio externo no disponible | No reintentar (se considera crítico) → devolver `503 SERVICE_UNAVAILABLE`. |
| **Respuesta inválida / payload incompleto** | JSON mal formado o falta de campos obligatorios | Registrar `invalid_response` → devolver `503 SERVICE_UNAVAILABLE`. |
| **Geocodificación sin resultados** | `[]` o `null` en Nominatim | Devolver `422 GEOCODIFICACION_FALLIDA`. |
| **Clima adverso** | Umbrales RN02 superados | Devolver `422 CLIMA_ADVERSE`. |

**Importante**: Cuando una falla es considerada *crítica* (HTTP 5xx, timeout, respuesta inválida), el flujo de `PlanificacionService` aborta la transacción antes de intentar persistir en la base de datos. No se ejecutan reintentos ni fallback a datos cacheados, cumpliendo con la regla de que una falla externa impide la escritura.
---

## 8. Fuentes de Datos Geográficos <a name="fuentes-geograficas"></a>
| Fuente | Tipo de dato | Cobertura | Actualización | Licencia |
|--------|--------------|-----------|----------------|----------|
| OpenStreetMap (OSMF) | Mapas vectoriales y POI | Global | Replicación continua (≈ cada 24 h) | ODbL |
| Nominatim (OSMF) | Geocodificación (dirección ↔ coordenadas) | Global | En tiempo real (dependiendo de la actualización de OSM) | ODbL |
| OSRM (OSMF) | Cálculo de rutas | Global | Basado en OSM, actualizado con la réplica de OSM | ODbL |
| Open‑Meteo | Variables atmosféricas | Global | Cada hora | CC‑0 (public domain) |
---

## 9. Ejemplos Reproducibles con Mocks <a name="ejemplos-con-mocks"></a>
Los fixtures utilizados en los tests del proyecto se encuentran bajo `src/test/resources/mocks/`:
| Cliente | Fixture | Descripción |
|--------|---------|-------------|
| `NominatimClientTest` | `nominatim/success.json` | Respuesta exitosa con un único waypoint. |
| `NominatimClientTest` | `nominatim/empty.json` | Respuesta vacía → dispara `422 GEOCODIFICACION_FALLIDA`. |
| `OsrmClientTest` | `osrm/trip_success.json` | Ruta válida con `distance` y `duration`. |
| `OsrmClientTest` | `osrm/trip_error.json` | Status 502 o payload sin `trips`. |
| `OpenMeteoClientTest` | `openmeteo/extreme.json` | Valores que superan los umbrales RN02. |
| `OpenMeteoClientTest` | `openmeteo/normal.json` | Valores dentro de rangos aceptables. |

**Cómo ejecutarlos** (JUnit):
```bash
./mvnw test -Dtest=NominatimClientTest
./mvnw test -Dtest=OsrmClientTest
./mvnw test -Dtest=OpenMeteoClientTest
```
Los tests cargan los fixtures mediante `WireMock` (configurado en `src/test/java/.../WireMockConfig.java`). Cada fixture está versionado y referenciado en el **Decision Log** con la etiqueta `t44-mocks-v1.0`.
---

## 10. Registro de Decisiones (Decision Log) <a name="decision-log"></a>
| Fecha | Decisión | Rationale | Stakeholder |
|------|----------|-----------|-------------|
| 2026‑10‑12 | Adoptar Nominatim, OSRM y Open‑Meteo como fuentes externas | Son servicios públicos sin necesidad de credenciales, alineados con la arquitectura vigente. | Arquitecto Backend |
| 2026‑10‑15 | Definir umbrales críticos de clima (RN02) | Cumplir con los requisitos de bloqueo por clima extremo. | PO – Producto |
| 2026‑10‑18 | Versionar mocks bajo tag `t44-mocks-v1.0` | Facilitar auditoría y reproducibilidad de pruebas. | Equipo de QA |
| 2026‑10‑20 | Documentar política de timeout de 5 s y error 503 como abortar transacción | Garantizar que fallas externas impidan la escritura en la base de datos. | Equipo de Desarrollo |
---

## 11. Checklist de Auditoría <a name="checklist"></a>
- [ ] **Catálogo de APIs** incluye Nominatim, OSRM y Open‑Meteo con URL base, método, parámetros y encabezados.
- [ ] **Endpoints** documentados con timeout (5 s) y códigos de error de negocio (422, 503).
- [ ] **Criterios climáticos (RN02)** listados y enlazados a `OpenMeteoClient`.
- [ ] **Manejo de rate‑limits** descrito y configurado en `RateLimiter` (Redis).
- [ ] **Gestión de fallas** refleja el comportamiento real del `PlanificacionService` (abort → no persistir).
- [ ] **Fuentes geográficas** coincide con los servicios realmente consumidos (OSMF y Open‑Meteo).
- [ ] **Mocks** utilizados en los tests (`src/test/resources/mocks/*`) están versionados y citados en el Decision Log.
- [ ] **Decision Log** contiene fechas, descripciones y responsables para cada cambio relevante.
- [ ] **Checklist** está marcado sólo cuando la evidencia está disponible (ej. logs de CI, artefactos de pruebas).
- [ ] **Documentación** revisada y aprobada por Arquitecto Backend, QA y Seguridad.

---

*Este documento está versionado bajo `docs/api_externas/T44_Documentation.md` y se actualiza con cada release mediante el tag `t44-vX.Y`.*