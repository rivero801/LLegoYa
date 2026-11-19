# DER de LlegoYa

Este diagrama corrige la relación entre `PEDIDO` y `PARADA` para conservar el historial de cada visita. Las cardinalidades y campos fuera de esta relación reflejan el DER recibido como contexto; la propiedad de entidades y referencias entre microservicios debe confirmarse con T03.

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
    DIRECCION ||--o{ PARADA : destino

    VEHICULO ||--o{ ENTREGA : realiza
    ENTREGA ||--o{ PARADA : contiene
    PEDIDO ||--o{ PARADA : se_entrega_en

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
    }

    PARADA {
        Integer cod_Parada PK
        Integer id_Entrega FK
        Integer nro_Pedido FK
        Integer id_Direccion FK
        Integer id_Estado FK
        Integer orden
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
- Que un pedido no pueda estar asignado a dos entregas activas simultáneamente se valida como regla de negocio al planificar; no se impone con unicidad global sobre `nro_Pedido`.
- `cant_Intentos_Fallidos` cuenta resultados fallidos confirmados, no el número total de paradas. Una misma operación repetida no debe incrementar el contador dos veces.

## Ejemplo de tres intentos conservados

El pedido `101` se intenta entregar en tres recorridos. Cada fila de `PARADA` se conserva, aunque un intento haya fallado:

| Parada | Entrega | Resultado | Fallos acumulados | Estado del pedido |
| --- | --- | --- | ---: | --- |
| 501 | 70 | FALLIDA | 1 | PENDIENTE |
| 612 | 83 | FALLIDA | 2 | PENDIENTE |
| 744 | 96 | ENTREGADA | 2 | ENTREGADO |

Si la tercera parada también termina `FALLIDA`, el contador llega a 3 y el pedido pasa a `DEVUELTO`. En ambos casos quedan registradas las tres paradas; la parada anterior no se reutiliza ni se sobrescribe.
