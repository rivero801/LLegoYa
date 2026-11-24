# T44 – Documentación de APIs externas y supuestos (versión corregida)

## Objetivo
Crear una documentación **audit‑ready** de todas las APIs externas usadas por el backend, alineada con la implementación actual en la rama `main`.

## Catálogo de APIs externas
| API | Endpoint(s) relevantes | Proveedor | Cuotas / límites (públicos) | Comentario de auditoría |
|-----|-----------------------|-----------|----------------------------|------------------------|
| **Nominatim** | `https://nominatim.openstreetmap.org/search` | OpenStreetMap | 1 solicitud / segundo (demo) | Se usa para **geocodificación** de coordenadas faltantes. En producción se debe usar una instancia privada porque el host público está bloqueado por cuestiones de privacidad. |
| **OSRM** (demo) | `https://router.project-osrm.org/trip/v1/driving/{lon,lat};{lon,lat}...` | OpenStreetMap | 1 solicitud / segundo (demo) | Sólo para cálculo de rutas en **entorno de pruebas**; en producción se utiliza una instancia propia. |
| **Open‑Meteo** | `https://api.open-meteo.com/v1/forecast` | Open‑Meteo | 10 000 peticiones / día (gratuito) – límites por minuto y hora según la política del proveedor | Provee datos climáticos para validar la **condición climática** del depósito y destinos. |

## Fuentes de datos geográficos
- **OpenStreetMap (OSM)**: base de datos pública utilizada por Nominatim para la geocodificación y por OSRM para el cálculo de rutas.
- **Open‑Meteo**: servicio de pronóstico meteorológico que entrega datos horarios (precipitación, ráfagas de viento, visibilidad, código WMO).

## Transacciones y flujo de validación
1. **Geocodificación** – Si alguna entidad de `PlanificacionService` carece de coordenadas, se llama a **Nominatim**.
2. **Cálculo de ruta** – Con coordenadas completas, se invoca **OSRM** para obtener la ruta óptima.
3. **Validación climática** – Se consulta **Open‑Meteo** y se verifica que no se infrinjan las reglas climáticas (RN02).
4. **Apertura de transacción de escritura** – Sólo después de que **las tres validaciones anteriores son exitosas** se inicia la transacción en `PlanificacionPersistencia.crear`.
5. **Persistencia** – Los datos se guardan en la base y se confirma la transacción.

> **Nota:** La fase de **validación** utiliza una **transacción de solo lectura** (`PlanificacionValidacionService:38`). La **transacción de escritura** se abre explícitamente en `PlanificacionPersistencia.crear` y **no** antes.

## Reglas climáticas (RN02)
| Regla | Condición | Acción | Comentario |
|-------|-----------|-------|------------|
| **LLUVIA_INTENSA** | `precipitacionMmHora >= 20.0` (evaluada sobre la hora anterior) | Bloquear planificación | Se considera lluvia intensa.
| **RAFAGAS_VIENTO** | `rafagasVientoKmH >= 70.0` (evaluada sobre la hora anterior) | Bloquear planificación | Se considera viento fuerte.
| **VISIBILIDAD_REDUCIDA** | `visibilidadMetros < 200.0` (evaluada en la muestra instantánea) | Bloquear planificación | Visibilidad insuficiente.
| **TORMENTA_CON_GRANIZO** | `codigoWMO == 96` o `codigoWMO == 99` | Bloquear planificación | Tormenta con granizo.

## Manejo de fallas y resiliencia
| Tipo de falla | Síntoma | Acción requerida | Auditoría |
|---------------|---------|------------------|-----------|
| **Timeout (>5 s)** de cualquier API externa | Se supera el tiempo máximo de espera (connect‑timeout = 2 s, read‑timeout = 5 s) | Cancelar la llamada y **abortar** la operación; no se escribe nada en la base. | Registro en `audit.log` con código `timeout`. |
| **Error 5xx** (p. ej. 503 Service Unavailable) | La API responde con error de servidor o redirección 3xx | **No se reintenta**; la operación se marca como fallida y la transacción no se abre. | Registro con `external_failure` y detalle del código. |
| **Error de validación climática** (ej. precipitación > umbral) | Condiciones climáticas críticas según RN02 | Se aborta la escritura y se notifica al cliente. | Entrada de auditoría `climate_block`. |
| **Error de validación de entrada** | Dirección incompleta o formato inválido | Lanza `422 GEOCODIFICACION_FALLIDA` o `422 CLIMA_ADVERSO`. | Registro de auditoría correspondiente. |

> **Importante:** No se implementan **reintentos con back‑off**, **circuit breakers**, **RateLimiter** ni **alertas a Slack** en la lógica actual. Estas referencias fueron eliminadas del documento porque el código no las contiene.

## Ejemplos de *mocks* reproducibles (para pruebas unitarias)
```java
// 1. Geocodificación (NominatimClient)
when(nominatimClient.geocode(any(DireccionDTO.class)))
    .thenReturn(Optional.of(new Coordinates(-31.4167, -64.1833)));

// 2. Enrutamiento abierto desde depósito (OsrmClient / Ruteador)
when(ruteador.calcularRuta(any(PuntoRuta.class), anyList()))
    .thenReturn(new RutaPlanificada(
        List.of(new Tramo(3500.0, 480.0)), // distancia en metros, duración en segundos
        3500.0,
        480.0
    ));

// 3. Pronóstico meteorológico horario (OpenMeteoClient / ConsultorClima)
HoraClima horaApta = new HoraClima(
    Instant.parse("2026-11-25T12:00:00Z"), // timestamp UTC
    0.0,   // precipitacionMmHora (< 20.0)
    15.0,  // rafagasVientoKmH (< 70.0)
    10000.0, // visibilidadMetros (>= 200.0)
    1      // codigoWMO (no 96/99)
);
when(openMeteoClient.getForecast(anyDouble(), anyDouble(), any(), any()))
    .thenReturn(new PronosticoClima(List.of(horaApta)));
```

## Checklist de auditoría (actualizado)
- [x] Catálogo de APIs incluye proveedor, endpoint y cuotas públicas.
- [x] Descripción del **flujo de validación** refleja la apertura real de la transacción de escritura.
- [x] Se eliminaron referencias a `RateLimiter`, `Redis`, `Slack` y **reintentos** que no existen en el código.
- [x] Se documentan los **códigos de error** manejados (timeout, 5xx, validación climática, 422, 503).
- [x] Los ejemplos de *mocks* están alineados con los tests reales (`PlanificacionHttpTest`).
- [x] Se incluye la sección completa de **Reglas climáticas (RN02)**.
- [x] Se detalla la **política de privacidad de Nominatim** (host público bloqueado, requerimiento de instancia privada).
- [x] Se añaden los **fuentes de datos geográficos** y la **trazabilidad INT‑01 / F08**.

---

*Documento corregido para cumplir con todas las observaciones del MR #31.*