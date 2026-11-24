# T44 — APIs externas y supuestos de planificación

## Objetivo y alcance

Este documento describe las dependencias externas que usa `entregas-service` para planificar entregas: geocodificación con Nominatim, ruteo con OSRM y pronóstico horario con Open-Meteo. También registra sus límites de uso, el tratamiento de fallas y las reglas climáticas RN02. Los endpoints y unidades indicados corresponden a la configuración y los clientes presentes en el código.

## Catálogo de proveedores

| Proveedor | Endpoint usado | Límites y condiciones relevantes | Uso en LlegoYa |
| --- | --- | --- | --- |
| Nominatim | `{baseUrl}/search?q=...&format=jsonv2&limit=1&countrycodes=ar` | La instancia pública limita el uso a un máximo de una petición por segundo, exige un `User-Agent` que identifique la aplicación y prohíbe enviar datos personales o confidenciales. LlegoYa rechaza explícitamente `nominatim.openstreetmap.org`; debe configurarse una instancia propia o autorizada. | Geocodifica una dirección de depósito o destino cuando no tiene latitud y longitud. El cliente consulta calle, altura, ciudad y provincia, por lo que la elección del proveedor debe considerar la privacidad de las direcciones. |
| OSRM | `{baseUrl}/trip/v1/driving/{lon,lat};...` | El servidor demo `router.project-osrm.org` es para uso razonable y no comercial, recomienda no superar una petición por segundo y no garantiza disponibilidad, latencia ni actualización de datos. Para cargas mayores o producción se debe operar una instancia propia o contratar otro proveedor. | Calcula el orden de visita, distancia y duración del recorrido abierto: parte del depósito y termina en cualquiera de los destinos, sin regreso obligatorio al origen. |
| Open-Meteo | `{baseUrl}/v1/forecast` | El acceso gratuito es para uso no comercial. Los límites publicados son 600 llamadas por minuto, 5.000 por hora, 10.000 por día y 300.000 por mes. La licencia de los datos requiere atribución CC BY 4.0. Revisar la política vigente antes de cambiar el uso o el volumen. | Consulta precipitación, ráfagas de viento, visibilidad y código meteorológico WMO por hora para el depósito y cada destino distinto. |

Fuentes de políticas y límites consultadas el 24 de noviembre de 2026: [política de uso de Nominatim](https://operations.osmfoundation.org/policies/nominatim/), [servidor demo de OSRM](https://github.com/Project-OSRM/osrm-backend/wiki/Demo-server) y [precios y límites de Open-Meteo](https://open-meteo.com/en/pricing). Estas políticas pueden cambiar; los límites de terceros no son una garantía de disponibilidad del servicio.

### Privacidad y datos geográficos

Nominatim y OSRM usan datos de OpenStreetMap. Open-Meteo es un proveedor meteorológico distinto y recibe coordenadas, no direcciones postales. El cliente de Nominatim evita incluir la consulta o el cuerpo del proveedor en los mensajes de error y la configuración impide usar el host público de Nominatim con direcciones de entrega. No deben enviarse nombres, teléfonos ni otra información personal a proveedores externos. Cuando se publiquen mapas o resultados derivados de OSM, debe mostrarse la atribución correspondiente.

La URL de Nominatim es configurable mediante `NOMINATIM_BASE_URL` y su uso se habilita con `NOMINATIM_ENABLED`. Nominatim permanece deshabilitado por defecto y requiere una URL explícita al habilitarse. OSRM y Open-Meteo permiten configurar sus bases mediante `OSRM_BASE_URL` y `OPEN_METEO_BASE_URL`; por defecto usan el servidor demo de OSRM y el endpoint gratuito de Open-Meteo.

## Secuencia de planificación y transacciones

1. `PlanificacionValidacionService.validar(...)` realiza las verificaciones iniciales de datos locales dentro de una transacción de solo lectura.
2. Fuera de esa transacción, `PlanificacionService` resuelve coordenadas faltantes mediante `Geocodificador`, solicita una ruta al puerto `Ruteador` y consulta el clima mediante `ClimaService` / `ConsultorClima`.
3. Solo si las validaciones externas finalizan correctamente, se llama a `PlanificacionPersistencia.crear(...)`, que guarda la entrega, las paradas, el historial y las reservas dentro de su transacción de escritura.

Una falla de proveedor o un bloqueo por clima ocurre antes de la persistencia de la nueva planificación. La transacción de solo lectura no engloba las llamadas HTTP externas y la transacción de escritura no se abre antes de que estas terminen.

## Reglas climáticas RN02

| Regla | Condición que bloquea | Ventana temporal evaluada |
| --- | --- | --- |
| Lluvia intensa | Precipitación `>= 20 mm/h` | Agregado correspondiente a la hora precedente. |
| Ráfagas de viento | Ráfagas `>= 70 km/h` | Agregado correspondiente a la hora precedente. |
| Visibilidad reducida | Visibilidad `< 200 m` | Muestra instantánea. |
| Tormenta con granizo | Código WMO `96` o `99` | Muestra horaria definida por el pronóstico. |

Una condición adversa produce `422 CLIMA_ADVERSO` e informa las reglas y horas afectadas. Si el pronóstico es nulo, incompleto, corrupto o contiene valores no válidos, la planificación falla cerrada: no se interpreta como clima apto y se devuelve `503 SERVICE_UNAVAILABLE`.

## Fallas de proveedores y respuesta

| Situación | Comportamiento implementado |
| --- | --- |
| Timeout, error de red, respuesta HTTP no exitosa o redirección no aceptada | El cliente del proveedor propaga indisponibilidad como `503 SERVICE_UNAVAILABLE` (`SERVICIO_REMOTO_NO_DISPONIBLE`). No se inicia la persistencia de la nueva planificación. |
| Respuesta de Open-Meteo incompleta, inválida o corrupta | Se rechaza como indisponibilidad del proveedor (`503 SERVICE_UNAVAILABLE`); los campos faltantes nunca se convierten en valores aptos. |
| Dirección incompleta o sin resultado geográfico | Nominatim responde con `422 GEOCODIFICACION_FALLIDA`. |
| Pronóstico válido que supera uno o más umbrales RN02 | `ClimaService` responde `422 CLIMA_ADVERSO` con el detalle de las condiciones adversas. |

Los clientes de Nominatim, OSRM y Open-Meteo tienen timeouts configurados por separado: conexión de 2 segundos y lectura de 5 segundos por defecto. La duración total de la planificación puede ser mayor porque puede consultar varios puntos y proveedores.

No hay un archivo `audit.log`, una tabla de auditoría ni códigos persistidos `timeout`, `external_failure` o `climate_block` implementados para estas llamadas. Tampoco se reintentan automáticamente estas solicitudes ni se implementa un `RateLimiter` para estos tres proveedores. La aplicación devuelve el error descrito arriba; no debe documentarse como una operación guardada o marcada como fallida en una auditoría de dominio.

## Ejemplos de mocks con los puertos reales

Estos fragmentos usan Mockito y las firmas reales de los puertos. Se pueden incorporar a una prueba unitaria con los imports estáticos habituales de Mockito.

```java
// Geocodificación: el puerto devuelve Coordenadas directamente.
Geocodificador geocodificador = mock(Geocodificador.class);
when(geocodificador.geocodificar(any(DireccionDTO.class)))
        .thenReturn(new Coordenadas(-31.4167, -64.1833));

// Ruteo: el orden contiene índices de destinos; Tramo es un tipo anidado.
Ruteador ruteador = mock(Ruteador.class);
when(ruteador.calcularRuta(any(PuntoRuta.class), anyList()))
        .thenReturn(new RutaPlanificada(
                List.of(0),
                3500.0,
                480.0,
                List.of(new RutaPlanificada.Tramo(3500.0, 480.0))));

// Clima: el puerto recibe coordenadas y duración, y devuelve un pronóstico horario.
ConsultorClima consultorClima = mock(ConsultorClima.class);
when(consultorClima.consultar(any(Coordenadas.class), any(Duration.class)))
        .thenReturn(new PronosticoClima(List.of(
                new HoraClima(
                        Instant.parse("2026-11-25T12:00:00Z"),
                        0.0,      // precipitación: menor que 20 mm/h
                        15.0,     // ráfagas: menores que 70 km/h
                        10000.0,  // visibilidad: mayor o igual que 200 m
                        1))));    // WMO: no es 96 ni 99
```

Los clientes HTTP concretos también tienen pruebas de transporte con servidores locales simulados: `NominatimTransportTest`, `OsrmTransportTest` y `OpenMeteoTransportTest`. Estas pruebas no dependen de Internet. Los ejemplos anteriores son mocks de los puertos de planificación y no sustituyen esas pruebas de contrato HTTP.

## Checklist de revisión

- [x] Se documentan endpoints, proveedores y límites de uso conocidos.
- [x] Se explican privacidad y fuentes de datos geográficos.
- [x] El flujo de transacciones coincide con `PlanificacionValidacionService` y `PlanificacionPersistencia`.
- [x] RN02 contiene umbrales, unidades y momento de evaluación.
- [x] Las respuestas ante fallas corresponden a las excepciones y códigos actuales.
- [x] Los mocks usan las interfaces, tipos y firmas reales.
- [x] No se atribuyen a estas integraciones auditoría, reintentos o limitadores inexistentes.
