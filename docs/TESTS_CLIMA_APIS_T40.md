# Documentación Técnica T40 — Tests de Clima Extremo y APIs Caídas

## 1. Identificación y Objetivos
- **Tarea:** T40 — Tests de clima extremo y APIs caídas.
- **Módulo principal:** `entregas-service` (LlegoYa - Grupo 75).
- **Requisitos cubiertos:** RN02 (reglas climáticas), F04 (integraciones externas), F08 (planificación y manejo de fallas).
- **Criterio de aceptación:** Bloqueo demostrable y automatizado ante fenómenos meteorológicos extremos y caídas de proveedores (Nominatim, OSRM, Open-Meteo), sin depender de servicios externos reales ni esperas climáticas.

---

## 2. Escenarios Cubiertos y Respuestas HTTP

### 2.1. Reglas Climáticas (RN02)
El sistema evalúa las condiciones meteorológicas en el depósito de origen y en todos los destinos del recorrido a lo largo de la ventana temporal del viaje en horario UTC:
- **Precipitación intensa:** Umbral $\ge 20.0\text{ mm/h}$.
  - Normal ($< 20.0\text{ mm/h}$): Permitido.
  - En el umbral ($= 20.0\text{ mm/h}$) y superior ($> 20.0\text{ mm/h}$): Rechazado con **HTTP 422** y código de error funcional `CLIMA_ADVERSO`.
- **Ráfagas de viento:** Umbral $\ge 70.0\text{ km/h}$.
  - Normal ($< 70.0\text{ km/h}$): Permitido.
  - En el umbral ($= 70.0\text{ km/h}$) y superior ($> 70.0\text{ km/h}$): Rechazado con **HTTP 422** y código `CLIMA_ADVERSO`.
- **Visibilidad reducida:** Umbral $< 200.0\text{ m}$.
  - Normal ($\ge 200.0\text{ m}$): Permitido.
  - En el umbral ($= 200.0\text{ m}$): Permitido (el límite estricto de corte es inferior a 200 m).
  - Inferior ($< 200.0\text{ m}$): Rechazado con **HTTP 422** y código `CLIMA_ADVERSO`.
- **Tormenta con granizo:** Códigos meteorológicos WMO 96 y 99.
  - Códigos 96 y 99: Rechazados con **HTTP 422** y código `CLIMA_ADVERSO`.
  - Códigos normales o tormentas sin granizo (ej. 0..3, 45, 95, 97): Permitidos si el resto de las variables no superan los umbrales.
- **Códigos inválidos o desconocidos:** Rechazados con **HTTP 503** y código `SERVICIO_REMOTO_NO_DISPONIBLE` (falla técnica de proveedor).
- **Combinaciones adversas:** El sistema reporta todas las alertas acumuladas, priorizando el peor valor de cada variable.

### 2.2. Indisponibilidad de APIs Externas (F04)
- **Nominatim (Geocodificación):**
  - Dirección sin resultados (`[]`): **HTTP 422** `GEOCODIFICACION_FALLIDA` (error de negocio/validación).
  - Dirección incompleta o inválida: **HTTP 422** `GEOCODIFICACION_FALLIDA`.
  - Proveedor caído (5xx, 4xx, 429), timeouts de conexión o lectura, JSON malformado o payload nulo: **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.
  - No propagación de credenciales ni redirecciones inseguras: comprobado a nivel de transporte (`HttpClient.Redirect.NEVER`).
- **OSRM (Enrutamiento):**
  - Ruta no calculable (`NoRoute`): **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.
  - Proveedor caído (500, 400), timeouts de conexión o lectura, falla de red, JSON malformado: **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.
  - Respuestas incompletas o medidas inválidas (distancia/duración negativa, origen desalineado, waypoints faltantes): **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.
- **Open-Meteo (Pronóstico meteorológico):**
  - Proveedor caído (500, 400, 302), timeouts de conexión o lectura, falla de red: **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.
  - Payloads corruptos, claves JSON duplicadas, arreglos horarios desalineados, unidades incompatibles: **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.
  - Cobertura temporal insuficiente o fuera del horizonte de 16 días: **HTTP 503** `SERVICIO_REMOTO_NO_DISPONIBLE`.

### 2.3. Orquestación y Ausencia de Persistencia Parcial (F08)
Durante la planificación en `PlanificacionService`:
1. Si falla la validación o Nominatim, la ejecución se interrumpe de inmediato (**short-circuit**): no se invoca a OSRM, ni a Open-Meteo, ni al repositorio de persistencia.
2. Si falla OSRM, no se invoca a Open-Meteo ni a persistencia.
3. Si el clima es adverso o el proveedor meteorológico está caído, no se ejecuta ninguna llamada a `PlanificacionPersistencia`.
4. Ninguna fila es insertada en `entrega`, `parada` o `historico_estado_entregas`, preservando el estado de los recursos (`vehiculo` permanece en `DISPONIBLE`, pedidos permanecen en `PENDIENTE`).

---

## 3. Suites de Pruebas y Mecanismos de Simulación

| Suite | Nivel | Simulación | Casos probados |
|---|---|---|---|
| `ReglasClimaTest` | Unitario puro | En memoria | Umbrales exactos de lluvia, viento, visibilidad, WMO 96/99, valores superiores/inferiores y combinaciones (33 tests). |
| `PronosticoClimaTest` | Unitario puro | En memoria | Invariantes de orden cronológico, duplicados y validación horaria (5 tests). |
| `NominatimClientTest` | Integración cliente | `MockRestServiceServer` | Contratos de geocodificación, codificación URL, respuestas vacías (422) y errores de red (11 tests). |
| `NominatimPropertiesTest` | Unitario | En memoria | Validación de propiedades, URLs y headers (4 tests). |
| `NominatimTransportTest` | Integración transporte | `HttpServer` local (loopback) | Connect/read timeouts reales, rechazo de redirecciones 302, no filtrado de credenciales y sanitización de errores (7 tests). |
| `OsrmClientTest` | Integración cliente | `MockRestServiceServer` | Orden óptimo, validación de distancias, waypoints y NoRoute (17 tests). |
| `OsrmPropertiesTest` | Unitario | En memoria | Validación de configuración OSRM (3 tests). |
| `OsrmTransportTest` | Integración transporte | `HttpServer` local (loopback) | Connect/read timeouts reales, no redirección, no filtrado de cabeceras sensibles y sanitización (7 tests). |
| `OpenMeteoClientTest` | Integración cliente | `MockRestServiceServer` | Validación estricta de JSON, unidades, horizonte 16 días y series cronológicas (103 tests). |
| `OpenMeteoPropertiesTest` | Unitario | En memoria | Validación de URLs y timeouts de Open-Meteo (14 tests). |
| `OpenMeteoTransportTest` | Integración transporte | `HttpServer` local (loopback) | Timeouts de cabecera y cuerpo, rechazo de redirección, duplicados JSON y sanitización (16 tests). |
| `ClimaServiceTest` | Integración servicio | Mockito (`ConsultorClima`) | Comportamiento del servicio de clima ante pronósticos aptos, adversos y fallas técnicas (5 tests). |
| `PlanificacionClimaExtremoApisCaidasTest` | Integración flujo | Mockito aislado | Orquestación completa de `PlanificacionService`: 13 escenarios cubriendo los 9 casos del enunciado, short-circuiting y ausencia de persistencia (13 tests). |
| `PlanificacionValidacionServiceTest` | Integración validación | Mockito / Repositorios | Validaciones de elegibilidad y capacidades (26 tests). |
| `PlanificacionHttpTest` | Integración HTTP E2E | Servidor HTTP embebido + Spring Boot | Verificación HTTP completa contra endpoints y contratos reales (ampliada con escenarios climáticos y caídas). |

---

## 4. Comandos para Reproducir las Pruebas

Desde la raíz del repositorio:

### 4.1. Ejecutar suites unitarias y de transporte de T40 (264 pruebas sin dependencias externas)
```powershell
.\mvnw.cmd test -pl entregas-service -am "-Dtest=ReglasClimaTest,PronosticoClimaTest,NominatimClientTest,NominatimPropertiesTest,NominatimTransportTest,OsrmClientTest,OsrmPropertiesTest,OsrmTransportTest,OpenMeteoClientTest,OpenMeteoPropertiesTest,OpenMeteoTransportTest,ClimaServiceTest,PlanificacionClimaExtremoApisCaidasTest,PlanificacionValidacionServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

### 4.2. Ejecutar individualmente las suites nuevas de T40
```powershell
# Pruebas integrales de flujo de planificación y ausencia de persistencia
.\mvnw.cmd test -pl entregas-service -am "-Dtest=PlanificacionClimaExtremoApisCaidasTest" "-Dsurefire.failIfNoSpecifiedTests=false"

# Pruebas de transporte real con timeouts para Nominatim
.\mvnw.cmd test -pl entregas-service -am "-Dtest=NominatimTransportTest" "-Dsurefire.failIfNoSpecifiedTests=false"

# Pruebas de transporte real con timeouts para OSRM
.\mvnw.cmd test -pl entregas-service -am "-Dtest=OsrmTransportTest" "-Dsurefire.failIfNoSpecifiedTests=false"

# Pruebas unitarias de reglas climáticas
.\mvnw.cmd test -pl entregas-service -am "-Dtest=ReglasClimaTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

### 4.3. Pruebas HTTP E2E con PostgreSQL (requiere `llegoya_db` activo)
```powershell
.\mvnw.cmd test -pl entregas-service -am "-Dtest=PlanificacionHttpTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

---

`PlanificacionHttpTest` se omite en la suite normal si no está definida `ENTREGAS_DB_URL`. Para ejecutarla, configurá también `ENTREGAS_APP_USER`, `ENTREGAS_APP_PASSWORD`, `ENTREGAS_MIGRATOR_USER` y `ENTREGAS_MIGRATOR_PASSWORD`. El Compose raíz publica PostgreSQL en `127.0.0.1:5433`; el Compose aislado de PostgreSQL usa `127.0.0.1:5432`. Ver [README: PostgreSQL local](../README.md#postgresql-local) para los valores y comandos.

## 5. Limitaciones Conocidas y Dependencias
- **PostgreSQL local:** Las pruebas de integración JDBC que acceden a base real (`PlanificacionHttpTest`, `EntregasRepositoryTests`, `PostgresConnectionIT`) requieren `llegoya_db` inicializada y credenciales de app y migración. Las suites unitarias, de transporte con servidor loopback y orquestación climática no requieren PostgreSQL.
