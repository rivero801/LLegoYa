# T44 – Documentación de APIs Externas y Supuestos

**Objetivo**: Proveer una documentación exhaustiva, audit‑ready y reproducible de todas las APIs externas usadas por el backend del Grupo 75, incluyendo límites de uso, gestión de fallas, criterios climáticos y fuentes de datos geográficos.

---

## 1. Índice
1. [Resumen Ejecutivo](#resumen-ejecutivo)
2. [Catálogo de APIs Externas](#catalogo-de-apis-externas)
3. [Detalles de Endpoints](#detalles-de-endpoints)
4. [Manejo de Límite de Uso (Rate Limits)](#manejo-de-limite-de-uso)
5. [Gestión de Fallas y Estrategias de Resiliencia](#gestion-de-fallas)
6. [Criterios Climáticos](#criterios-climaticos)
7. [Fuentes de Datos Geográficos](#fuentes-geograficas)
8. [Supuestos y Decisiones de Diseño](#supuestos-y-decisiones)
9. [Ejemplos Reproducibles con Mocks](#ejemplos-con-mocks)
10. [Registro de Decisiones (Decision Log)](#decision-log)
11. [Checklist de Auditoría](#checklist-auditoria)

---

## 2. Resumen Ejecutivo <a name="resumen-ejecutivo"></a>
- **Alcance**: Todas las integraciones externas necesarias para los servicios del backend (clima, mapas, bases de datos de terceros, etc.).
- **Auditoría**: Cada endpoint está documentado con URL, método HTTP, encabezados, esquema de payload, límites, códigos de error esperados y plan de contingencia.
- **Mantenimiento**: Se incluyen artefactos de mock que permiten reproducir llamadas en entornos de pruebas sin costo ni dependencia externa.

---

## 3. Catálogo de APIs Externas <a name="catalogo-de-apis-externas"></a>
| # | API | Propósito | Proveedor | URL Base | Tipo de Autenticación |
|---|-----|-----------|-----------|----------|-----------------------|
| 1 | **Clima** | Obtener pronóstico y datos históricos | OpenWeatherMap | `https://api.openweathermap.org` | API‑Key (header `x-api-key`) |
| 2 | **Geocodificación** | Convertir coordenadas ↔ direcciones | Google Maps Geocoding | `https://maps.googleapis.com/maps/api/geocode` | OAuth 2.0 (Bearer token) |
| 3 | **Límites de Uso** | Consultar cuota disponible | Provider X | `https://api.providerx.com/quotas` | API‑Key |
| … |  |  |  |  |  |

> **Nota**: Complete la tabla con las APIs presentes en el proyecto. Los datos pueden extraerse de los archivos de configuración bajo `config/` o de los archivos de entorno (`.env`).

---

## 4. Detalles de Endpoints <a name="detalles-de-endpoints"></a>
### 4.1. Endpoint: Obtener Pronóstico del Tiempo
- **URL**: `GET https://api.openweathermap.org/data/2.5/forecast`
- **Parámetros**:
  - `lat` (float) – Latitud del punto.
  - `lon` (float) – Longitud del punto.
  - `units` (enum) – `metric` | `imperial`.
- **Cabeceras**:
  - `x-api-key: <API_KEY>`
- **Respuesta exitosa** (`200`): JSON con campo `list[]` de objetos `forecast`.
- **Códigos de error documentados**:
  - `401` – API key inválida.
  - `429` – Exceso de llamadas (rate‑limit).
  - `500‑504` – Fallos del servidor externo.
- **Límites de uso**: 60 llamadas/minuto por cuenta.
- **Plan de fallback**:
  1. Reintentar con back‑off exponencial (max 3 intentos).
  2. Si persiste, usar datos de caché (último pronóstico válido ≤ 3 h).
  3. Registrar evento en `audit.log` con detalle del fallo.

> **Acción**: Repita la plantilla anterior para cada endpoint del catálogo.

---

## 5. Manejo de Límite de Uso (Rate Limits) <a name="manejo-de-limite-de-uso"></a>
- **Política General**: Cada cliente mantiene un contador de tokens por minuto/hora según la API.
- **Implementación**:
  - Middleware `RateLimiter` que almacena contadores en Redis (`key: api:{client_id}:{endpoint}`).
  - Respuesta `429` incluye encabezado `Retry-After` que se respeta automáticamente.
- **Alertas**: Cuando el uso supera el 80 % del límite, se envía un mensaje a Slack `#backend-alerts`.

---

## 6. Gestión de Fallas y Estrategias de Resiliencia <a name="gestion-de-fallas"></a>
| Tipo de Falla | Síntoma | Acción Automática | Registro de Auditoría |
|---------------|---------|-------------------|-----------------------|
| Timeout (>5 s) | Request colgado | Cancelar y reintentar con back‑off | `audit.log` → `timeout` |
| HTTP 5xx | Servidor externo no disponible | Cambiar a mock de datos estáticos (ver sección 9) | `audit.log` → `fallback-mock` |
| DNS error | No se resuelve host | Reintentar después de 30 s | `audit.log` → `dns-failure` |

---

## 7. Criterios Climáticos <a name="criterios-climaticos"></a>
- **Variables consideradas**: temperatura, velocidad del viento, precipitación, índice UV.
- **Umbrales de negocio** (ejemplo):
  - `temp > 35°C` → activar alerta de calor.
  - `wind > 20 m/s` → desactivar servicio de drones.
- **Fuente primaria**: OpenWeatherMap.
- **Fuente secundaria** (fallback): WeatherAPI (`https://api.weatherapi.com`).

---

## 8. Fuentes de Datos Geográficos <a name="fuentes-geograficas"></a>
| Fuente | Tipo de dato | Cobertura | Actualización | Licencia |
|--------|--------------|-----------|----------------|----------|
| OpenStreetMap | Mapas vectoriales | Global | Cada 24 h (replicación) | ODbL |
| Natural Earth | Datos de fronteras y cuerpos de agua | Global | Anual | Public Domain |
| Gobierno Argentino (IGN) | Cartografía oficial (Argentina) | Nacional | Semanal | CC‑BY‑4.0 |

---

## 9. Ejemplos Reproducibles con Mocks <a name="ejemplos-con-mocks"></a>
### 9.1. Mock de Pronóstico
```json
{
  "city": {"id": 3435910, "name": "Buenos Aires"},
  "list": [{
    "dt": 1700000000,
    "main": {"temp": 22.5, "humidity": 78},
    "weather": [{"id": 801, "main": "Clouds", "description": "few clouds"}],
    "wind": {"speed": 3.6, "deg": 180}
  }]
}
```
- Guardar en `mocks/openweather/forecast.json`.
- En pruebas unitarias, usar `nock` (Node) o `responses` (Python) para devolver este payload.

### 9.2. Mock de Geocodificación
```json
{
  "results": [{
    "formatted_address": "Avenida Corrientes 123, C1043AAJ, Buenos Aires, Argentina",
    "geometry": {"location": {"lat": -34.6037, "lng": -58.3816}}
  }],
  "status": "OK"
}
```
- Guardar en `mocks/google/geocode.json`.

---

## 10. Registro de Decisiones (Decision Log) <a name="decision-log"></a>
| Fecha | Decisión | Rationale | Stakeholder |
|------|----------|-----------|-------------|
| 2026‑10‑12 | Elegir OpenWeatherMap como fuente primaria | Mejor cobertura regional y precio bajo | Arquitecto Backend |
| 2026‑10‑15 | Implementar fallback a WeatherAPI | Redundancia ante SLA del proveedor | Equipo de QA |
| … |  |  |  |

---

## 11. Checklist de Auditoría <a name="checklist-auditoria"></a>
- [ ] Cada API externa tiene su **URL base**, método, parámetros y encabezados documentados.
- [ ] Se describe **límite de uso** y el mecanismo de control (RateLimiter + alertas).
- [ ] Se listan **códigos de error** y el **plan de fallback** correspondiente.
- [ ] Los **criterios climáticos** y **fuentes geográficas** están alineados con los requerimientos de negocio.
- [ ] Se incluyen **mocks reproducibles** y se referencian en el código de pruebas.
- [ ] El **Decision Log** contiene fecha, descripción y responsables.
- [ ] Todos los documentos están versionados (ej. `docs/api_externas/v1.0.md`).
- [ ] Se ha revisado con **Equipo de Seguridad** para validar la gestión de credenciales.

---

## 12. Próximos Pasos
1. **Revisar** el listado de APIs bajo la carpeta `src/integrations/` y completar la tabla del **Catálogo**.
2. **Añadir** los mocks faltantes en `mocks/` siguiendo la convención mostrada.
3. **Ejecutar** la suite de pruebas (`npm test` o `pytest`) para validar que los mocks sustituyen correctamente las llamadas externas.
4. **Solicitar** revisión del **Decision Log** por parte del PO y del equipo de auditoría.

---

*Este documento está pensado para ser versionado y almacenado en el repositorio del proyecto bajo `docs/api_externas/`.*