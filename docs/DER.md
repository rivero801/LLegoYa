# DER de LlegoYa

Este diagrama conserva el historial de visitas en la relación entre `PEDIDO` y `PARADA` e incluye las reservas activas que gestiona Entregas.

```mermaid
erDiagram
    ESTADO ||--o{ VEHICULO : estado_actual
    ESTADO ||--o{ PARADA : estado_actual
    ESTADO ||--o{ HISTORICO_ESTADO_PEDIDO : registra
    ESTADO ||--o{ HISTORICO_ESTADO_ENTREGAS : registra

    PEDIDO ||--o{ HISTORICO_ESTADO_PEDIDO : tiene
    ENTREGA ||--o{ HISTORICO_ESTADO_ENTREGAS : tiene

    DEPOSITO ||--o{ PEDIDO : origina
    DEPOSITO ||--o{ VEHICULO : tiene
    DIRECCION ||--o{ DEPOSITO : ubica
    DIRECCION ||--o{ PEDIDO : destino
    DIRECCION ||--o{ PARADA : destino

    VEHICULO ||--o{ ENTREGA : realiza
    ENTREGA ||--o{ PARADA : contiene
    PEDIDO ||--o{ PARADA : se_entrega_en
    ENTREGA ||--o{ RESERVA_PEDIDO_ACTIVA : reserva
    ENTREGA ||--o| RESERVA_VEHICULO_ACTIVA : reserva
    VEHICULO ||--o| RESERVA_VEHICULO_ACTIVA : tiene
    PEDIDO ||..o| RESERVA_PEDIDO_ACTIVA : tiene

    ESTADO {
        Integer id_Estado PK
        String nombre
        String ambito
    }

    DIRECCION {
        Integer id_Direccion PK
        String calle
        Integer altura
        String piso
        String departamento
        String barrio
        String ciudad
        String provincia
        String codigoPostal
        Double longitud
        Double latitud
    }

    DEPOSITO {
        Integer id_Deposito PK
        Integer id_Direccion FK
        String nombre
        Boolean activo
    }

    VEHICULO {
        String cod_Matricula PK
        Integer id_Deposito FK
        Integer id_Estado FK
        Double capacidad_Peso
        Double capacidad_Volumen
    }

    PEDIDO {
        Integer nro_Pedido PK
        Integer id_Deposito FK
        Integer id_Entrega_Actual
        Integer id_Direccion FK
        String destinatario
        Double peso
        Double volumen
        Double valor_Declarado
        Boolean es_Fragil
        String token_Seguimiento UK
        DateTime fecha_Creacion
        Integer cant_Intentos_Fallidos
    }

    ENTREGA {
        Integer id_Entrega PK
        String cod_Matricula FK
        DateTime fecha_Inicio
        DateTime fecha_Fin
        Double distancia_Metros
        Double duracion_Segundos
    }

    PARADA {
        Integer cod_Parada PK
        Integer id_Entrega FK
        Integer nro_Pedido FK
        Integer id_Direccion FK
        Integer id_Estado FK
        Integer orden
        Double distancia_Tramo_Metros
        Double duracion_Tramo_Segundos
        String motivo_Fallo
        String motivo_Intento_Fallo
        Instant fecha_Intento_Fallo
        DateTime fecha_Resolucion
    }

    RESERVA_PEDIDO_ACTIVA {
        Integer nro_Pedido PK
        Integer id_Entrega FK
    }

    RESERVA_VEHICULO_ACTIVA {
        String cod_Matricula PK, FK
        Integer id_Entrega FK
    }

    HISTORICO_ESTADO_PEDIDO {
        Integer id_HistoricoEstado PK
        Integer nro_Pedido FK
        Integer id_Estado FK
        DateTime fecha_Inicio
        DateTime fecha_Fin
    }

    HISTORICO_ESTADO_ENTREGAS {
        Integer id_HistoricoEstado PK
        Integer id_Entrega FK
        Integer id_Estado FK
        DateTime fecha_Inicio
        DateTime fecha_Fin
    }
```

## Relación Pedido–Parada

- Un pedido puede tener cero o muchas paradas históricas: cada nuevo intento en un recorrido crea una parada propia.
- Cada parada corresponde a exactamente un pedido y pertenece a exactamente una entrega.
- `PARADA.nro_Pedido` no es único. Si Pedido y Entregas usan bases separadas, esta columna es una referencia lógica, no una clave foránea física entre bases.
- Cada `PEDIDO` referencia exactamente una dirección de destino mediante `PEDIDO.id_Direccion`; una dirección puede ser destino de varios pedidos.
- `PARADA.id_Direccion` registra la dirección de destino usada por ese intento y corresponde a `PEDIDO.id_Direccion`. Si Pedido y Entregas usan bases separadas, es una referencia lógica a una dirección propiedad de `pedidos-service`, no una clave foránea física entre bases.
- `reserva_pedido_activa` usa `nro_pedido` como clave primaria y referencia la entrega que lo tiene asignado. La relación con `PEDIDO` es lógica entre servicios. `vehiculo` tiene unicidad sobre `matricula_canonica(cod_matricula)`, por lo que `reserva_vehiculo_activa` usa una matrícula canónicamente única como clave primaria y referencia el vehículo y su entrega. Cada fila representa una reserva en una entrega `PLANIFICADO` o `EN_CURSO`. Al finalizar, se eliminan las reservas y el historial de asignaciones se conserva en las entregas y paradas.
- `cant_Intentos_Fallidos` cuenta resultados fallidos confirmados, no el número total de paradas. Una misma operación repetida no debe incrementar el contador dos veces.

## Ejemplo de tres intentos conservados

El pedido `101` se intenta entregar en tres recorridos. Cada fila de `PARADA` se conserva, aunque un intento haya fallado:

| Parada | Entrega | Resultado | Fallos acumulados | Estado del pedido |
| --- | --- | --- | ---: | --- |
| 501 | 70 | FALLIDA | 1 | PENDIENTE |
| 612 | 83 | FALLIDA | 2 | PENDIENTE |
| 744 | 96 | ENTREGADA | 2 | ENTREGADO |

Si la tercera parada también termina `FALLIDA`, el contador llega a 3 y el pedido pasa a `DEVUELTO`. En ambos casos quedan registradas las tres paradas; la parada anterior no se reutiliza ni se sobrescribe.


---

## Propiedad de Entidades, Direcciones y Referencias Interservicio (T03)

Si bien la persistencia reside en una única base de datos (`llegoya_db`), cada microservicio es dueño exclusivo de su dominio funcional y administra sus propias entidades a través de su API (coherente con C2 y los endpoints definidos en la Sección 7):

| Microservicio | Entidades que administra | Responsabilidad principal |
| :--- | :--- | :--- |
| **`pedidos-service`** | • `PEDIDO`<br>• `DIRECCION` *(direcciones de destino de pedidos)*<br>• `HISTORICO_ESTADO_PEDIDO` | Alta, modificación, cancelación, contador de intentos fallidos y token público de seguimiento del pedido. |
| **`entregas-service`** | • `DEPOSITO`<br>• `DIRECCION` *(direcciones de depósitos)*<br>• `VEHICULO`<br>• `ENTREGA`<br>• `PARADA`<br>• `HISTORICO_ESTADO_ENTREGAS` | Gestión de depósitos y flota, geocodificación, cálculo de rutas, planificación y ejecución de paradas. |

### Reglas de propiedad y referencias entre servicios
1. **Propiedad de `DIRECCION`:** Aunque la tabla `DIRECCION` sea única en el modelo de datos, cada microservicio gestiona únicamente los registros de su dominio: `entregas-service` crea/actualiza la dirección asociada a un `DEPOSITO`, y `pedidos-service` crea/actualiza la dirección de destino asociada a un `PEDIDO` mediante `PEDIDO.id_Direccion`.
2. **Referencia `PEDIDO.id_Deposito` → `DEPOSITO.id_Deposito`:** `entregas-service` es dueño de `DEPOSITO`. Al registrar o modificar un pedido, `pedidos-service` guarda `id_Deposito` y valida por API (`GET /depositos/{idDeposito}`) que exista y esté activo.
3. **Referencia lógica `PEDIDO.id_Entrega_Actual` → `ENTREGA.id_Entrega`:** identifica la entrega asociada mientras el pedido está `EN_RUTA`. Se limpia cuando se confirma un intento fallido; `comando_aplicado` conserva idempotentemente los comandos de inicio de ruta, entrega exitosa e intento fallido, con sus referencias a pedido, entrega y parada y la fecha de entrega cuando corresponde. No se crea una FK física entre microservicios.
4. **Referencia `PEDIDO.id_Direccion` → `DIRECCION.id_Direccion`:** Es una relación interna de `pedidos-service`; el pedido conserva la dirección de destino que devuelve en `PedidoResumenDTO`.
5. **Referencias `PARADA.nro_Pedido` → `PEDIDO.nro_Pedido` y `PARADA.id_Direccion` → `PEDIDO.id_Direccion`:** `pedidos-service` es dueño de `PEDIDO` y de su dirección destino. Al planificar una entrega (`POST /entregas`), `entregas-service` consulta los pedidos a `pedidos-service` para verificar estado (`PENDIENTE`), depósito común, peso y volumen, y crea cada `PARADA` con las referencias al pedido y a la dirección destino informadas por `PedidoResumenDTO`.

### DTOs de intercambio entre microservicios (`llegoya-commons`)
- **`DireccionDTO`**: `idDireccion`, `calle`, `altura`, `piso`, `departamento`, `barrio`, `ciudad`, `provincia`, `codigoPostal`, `latitud` (`Double`), `longitud` (`Double`).
- **`DepositoDTO`** *(Entregas → Pedidos)*: `idDeposito`, `nombre`, `activo`, `direccion` (`DireccionDTO`).
- **`PedidoResumenDTO`** *(Pedidos → Entregas)*: `nroPedido`, `idDeposito`, `estado`, `peso`, `volumen`, `esFragil`, `direccionDestino` (`DireccionDTO`).
