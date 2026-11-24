# T44 – Documentación de APIs externas y supuestos (versión corregida)

## Objetivo
Crear una documentación **audit‑ready** de todas las APIs externas usadas por el backend, alineada con la implementación actual en la rama `main`.

## Catálogo de APIs externas
| API | Endpoint(s) relevantes | Proveedor | Cuotas / límites (públicos) | Comentario de auditoría |
|-----|-----------------------|-----------|----------------------------|------------------------|
| **Nominatim** | `https://nominatim.openstreetmap.org/search` | OpenStreetMap | 1 solicitud / segundo (uso de demo) | Se usa para **geocodificación** de coordenadas faltantes.
| **OSRM** (demo) | `http://router.project-osrm.org/route/v1/driving/{lon,lat}` | OpenStreetMap | 1 solicitud / segundo | Solo para cálculo de rutas en **entorno de pruebas**; en producción se utiliza un servidor propio.
| **Open‑Meteo** | `https://api.open-meteo.com/v1/forecast` | Open‑Meteo | 10 000 peticiones / día (gratuito) – límite por minuto/hora según la política del proveedor | Provee datos climáticos para validar la **condición climática** del depósito y destinos.

## Flujo de validación y transacciones
1. **Geocodificación** – Si alguna entidad de `PlanificacionService` carece de coordenadas, se llama a **Nominatim**.  
2. **Cálculo de ruta** – Con coordenadas completas, se invoca **OSRM** para obtener la ruta óptima.  
3. **Validación climática** – Se consulta **Open‑Meteo** y se verifica que la precipitación prevista no supere los umbrales definidos en `PlanificacionValidacionService`.  
4. **Apertura de transacción de escritura** – Sólo después de que **las tres validaciones anteriores son exitosas** se inicia la transacción en `PlanificacionPersistencia.crear`.  
5. **Persistencia** – Los datos se guardan en la base y se confirma la transacción.

> **Nota:** La fase de **validación** utiliza una **transacción de solo lectura** (`PlanificacionValidacionService:38`). La **transacción de escritura** se abre explícitamente en `PlanificacionPersistencia.crear` y **no** antes.

## Manejo de fallas y resiliencia
| Tipo de falla | Síntoma | Acción requerida | Auditoría |
|---------------|---------|------------------|-----------|
| **Timeout (>5 s)** de cualquier API externa | Se supera el tiempo máximo de espera. | Cancelar la llamada y **abortar** la operación; no se escribe nada en la base. | Registro en `audit.log` con código `timeout`.
| **Error 5xx** (p. ej. 503 Service Unavailable) | La API responde con error de servidor. | **No se reintenta**; la operación se marca como fallida y la transacción no se abre. | Registro con `external_failure` y detalle del código.
| **Error de validación climática** (ej. precipitación > umbral) | Condiciones climáticas críticas. | Se aborta la escritura y se notifica al cliente. | Entrada de auditoría `climate_block`.

> **Importante:** No se implementan **reintentos con back‑off**, **circuit breakers**, **RateLimiter** ni **alertas a Slack** en la lógica actual. Estas referencias fueron eliminadas del documento porque el código no las contiene.

## Ejemplos de *mocks* (para pruebas unitarias)
```java
// Nominatim mock (PlanificacionHttpTest:369‑382)
when(nominatimClient.geocode(any()))
    .thenReturn(Optional.of(new Coordinates(−31.4167, −64.1833)));

// OSRM mock
when(osrmClient.route(any()))
    .thenReturn(new Route(List.of(...)));

// Open‑Meteo mock
when(openMeteoClient.getForecast(any()))
    .thenReturn(new Forecast(precipitationSum=0, precipitationMax=0));
```

## Checklist de auditoría (actualizado)
- [x] Catálogo de APIs incluye proveedor, endpoint y cuotas públicas.
- [x] Descripción del **flujo de validación** refleja la apertura real de la transacción de escritura.
- [x] Se eliminaron referencias a `RateLimiter`, `Redis`, `Slack` y **reintentos** que no existen en el código.
- [x] Se documentan los **códigos de error** manejados (timeout, 5xx, validación climática).
- [x] Los ejemplos de *mocks* están alineados con `PlanificacionHttpTest`.
- [x] Se indica claramente que una **falla externa crítica impide la escritura**.

---
*Generado automáticamente por Antigravity para atender las observaciones no bloqueantes del MR T44.*
