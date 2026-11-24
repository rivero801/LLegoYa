# DER de LlegoYa

Este DER refleja las entidades JPA y las migraciones Flyway actuales. El POM y Docker Compose levantan una instancia PostgreSQL con una base, **llegoya_db**, y dos esquemas aislados: **pedidos** y **entregas**. Cada microservicio usa su propio rol y esquema. No hay dos bases PostgreSQL ni dos contenedores de base de datos en la configuración actual.

Los nombres son los físicos en minúscula que crean las migraciones. Los prefijos del diagrama distinguen las tablas homónimas **direccion** y **estado**.

## Diagrama

~~~mermaid
erDiagram
    PEDIDOS_DIRECCION ||--o{ PEDIDOS_PEDIDO : destino
    PEDIDOS_PEDIDO ||--o{ PEDIDOS_HISTORICO_ESTADO_PEDIDO : historial
    PEDIDOS_ESTADO ||--o{ PEDIDOS_HISTORICO_ESTADO_PEDIDO : clasifica
    PEDIDOS_PEDIDO ||--o{ PEDIDOS_COMANDO_APLICADO : comandos

    ENTREGAS_DIRECCION ||--o{ ENTREGAS_DEPOSITO : ubicacion
    ENTREGAS_DEPOSITO ||--o{ ENTREGAS_VEHICULO : asignacion
    ENTREGAS_ESTADO ||--o{ ENTREGAS_VEHICULO : estado_actual
    ENTREGAS_VEHICULO ||--o{ ENTREGAS_ENTREGA : realiza
    ENTREGAS_ENTREGA ||--o{ ENTREGAS_PARADA : contiene
    ENTREGAS_ESTADO ||--o{ ENTREGAS_PARADA : estado_actual
    ENTREGAS_ENTREGA ||--o{ ENTREGAS_HISTORICO_ESTADO_ENTREGAS : historial
    ENTREGAS_ESTADO ||--o{ ENTREGAS_HISTORICO_ESTADO_ENTREGAS : clasifica

    ENTREGAS_ENTREGA ||--o{ ENTREGAS_RESERVA_PEDIDO_ACTIVA : reserva
    ENTREGAS_ENTREGA ||--o| ENTREGAS_RESERVA_VEHICULO_ACTIVA : reserva
    ENTREGAS_VEHICULO ||--o| ENTREGAS_RESERVA_VEHICULO_ACTIVA : tiene
    PEDIDOS_PEDIDO ||..o| ENTREGAS_RESERVA_PEDIDO_ACTIVA : tiene

    ENTREGAS_RESERVA_PEDIDO_ACTIVA {
        INTEGER nro_pedido PK
        INTEGER id_entrega FK
    }
    ENTREGAS_RESERVA_VEHICULO_ACTIVA {
        TEXT matricula_canonica PK
        VARCHAR_20 cod_matricula FK
        INTEGER id_entrega FK
    }
    PEDIDOS_ESTADO {
        INTEGER id_estado PK
        VARCHAR_50 nombre
        VARCHAR_50 ambito
    }
    PEDIDOS_DIRECCION {
        INTEGER id_direccion PK
        VARCHAR_255 calle
        INTEGER altura
        VARCHAR_50 piso
        VARCHAR_50 departamento
        VARCHAR_100 barrio
        VARCHAR_100 ciudad
        VARCHAR_100 provincia
        VARCHAR_20 codigo_postal
        DOUBLE_PRECISION longitud
        DOUBLE_PRECISION latitud
    }
    PEDIDOS_PEDIDO {
        INTEGER nro_pedido PK
        INTEGER id_deposito
        INTEGER id_entrega_actual
        INTEGER id_direccion FK
        VARCHAR_255 destinatario
        DOUBLE_PRECISION peso
        DOUBLE_PRECISION volumen
        DOUBLE_PRECISION valor_declarado
        BOOLEAN es_fragil
        VARCHAR_128 token_seguimiento UK
        TIMESTAMPTZ fecha_creacion
        INTEGER cant_intentos_fallidos
    }
    PEDIDOS_HISTORICO_ESTADO_PEDIDO {
        INTEGER id_historico_estado PK
        INTEGER nro_pedido FK
        INTEGER id_estado FK
        TIMESTAMPTZ fecha_inicio
        TIMESTAMPTZ fecha_fin
    }
    PEDIDOS_COMANDO_APLICADO {
        INTEGER id_comando PK
        VARCHAR_32 tipo
        INTEGER cod_parada
        INTEGER nro_pedido FK
        INTEGER id_entrega
        VARCHAR_100 clave_idempotencia
        TEXT motivo
        TIMESTAMPTZ fecha_intento
        TIMESTAMPTZ fecha_entrega
        VARCHAR_50 estado_resultado
        INTEGER cant_intentos_resultado
        TIMESTAMPTZ fecha_aplicacion
    }
    ENTREGAS_ESTADO {
        INTEGER id_estado PK
        VARCHAR_50 nombre
        VARCHAR_50 ambito
    }
    ENTREGAS_DIRECCION {
        INTEGER id_direccion PK
        VARCHAR_255 calle
        INTEGER altura
        VARCHAR_50 piso
        VARCHAR_50 departamento
        VARCHAR_100 barrio
        VARCHAR_100 ciudad
        VARCHAR_100 provincia
        VARCHAR_20 codigo_postal
        DOUBLE_PRECISION longitud
        DOUBLE_PRECISION latitud
    }
    ENTREGAS_DEPOSITO {
        INTEGER id_deposito PK
        INTEGER id_direccion FK
        VARCHAR_255 nombre
        BOOLEAN activo
    }
    ENTREGAS_VEHICULO {
        VARCHAR_20 cod_matricula PK
        INTEGER id_deposito FK
        INTEGER id_estado FK
        DOUBLE_PRECISION capacidad_peso
        DOUBLE_PRECISION capacidad_volumen
    }
    ENTREGAS_ENTREGA {
        INTEGER id_entrega PK
        VARCHAR_20 cod_matricula FK
        TIMESTAMP fecha_inicio
        TIMESTAMP fecha_fin
        DOUBLE_PRECISION distancia_metros
        DOUBLE_PRECISION duracion_segundos
    }
    ENTREGAS_PARADA {
        INTEGER cod_parada PK
        INTEGER id_entrega FK
        INTEGER nro_pedido
        INTEGER id_direccion
        INTEGER id_estado FK
        INTEGER orden
        DOUBLE_PRECISION distancia_tramo_metros
        DOUBLE_PRECISION duracion_tramo_segundos
        TIMESTAMP fecha_resolucion
        TEXT motivo_fallo
        VARCHAR_1000 motivo_intento_fallo
        TIMESTAMPTZ fecha_intento_fallo
    }
    ENTREGAS_HISTORICO_ESTADO_ENTREGAS {
        INTEGER id_historico_estado PK
        INTEGER id_entrega FK
        INTEGER id_estado FK
        TIMESTAMP fecha_inicio
        TIMESTAMP fecha_fin
    }
~~~

## Propiedad y claves

| Esquema | Tablas | Relaciones físicas |
|---|---|---|
| **pedidos** | **estado**, **direccion**, **pedido**, **historico_estado_pedido**, **comando_aplicado** | **pedido.id_direccion** → **direccion.id_direccion**; **historico_estado_pedido.nro_pedido** → **pedido.nro_pedido**; **historico_estado_pedido.id_estado** → **estado.id_estado**; **comando_aplicado.nro_pedido** → **pedido.nro_pedido**. |
| **entregas** | **estado**, **direccion**, **deposito**, **vehiculo**, **entrega**, **parada**, **historico_estado_entregas** | **deposito.id_direccion** → **direccion.id_direccion**; **vehiculo.id_deposito** → **deposito.id_deposito**; **vehiculo.id_estado** → **estado.id_estado**; **entrega.cod_matricula** → **vehiculo.cod_matricula**; **parada.id_entrega** → **entrega.id_entrega**; **parada.id_estado** → **estado.id_estado**; **historico_estado_entregas.id_entrega** → **entrega.id_entrega**; **historico_estado_entregas.id_estado** → **estado.id_estado**. |

Las referencias que cruzan dominios son lógicas aunque ambos esquemas estén en **llegoya_db**:

- **pedidos.pedido.id_deposito** y **pedidos.pedido.id_entrega_actual** identifican recursos de Entregas. No tienen FK.
- **entregas.parada.nro_pedido** y **entregas.parada.id_direccion** identifican el pedido y su dirección de destino en Pedidos. No tienen FK ni unicidad global. Cada reintento crea otra parada; la consulta y la validación se hacen por API.
- **entregas.parada.id_direccion** no apunta a **entregas.direccion**: esta última almacena las direcciones de depósitos.
- Cada servicio tiene su propio **estado**; **pedidos.estado** y **entregas.estado** no comparten tabla física.

## Tipos y restricciones físicas

**INTEGER** corresponde a **Integer**, **DOUBLE PRECISION** a **Double**, **BOOLEAN** a **Boolean**, y **TIMESTAMPTZ** a **Instant**. En Entregas, **fecha_inicio**, **fecha_fin** y **fecha_resolucion** son **TIMESTAMP** sin zona y se mapean a **LocalDateTime**. Las coordenadas están guardadas como longitud y latitud separadas, no como geometría.

En **pedidos**:

- **estado**: identidad **INTEGER** PK; **nombre** y **ambito** son **VARCHAR(50) NOT NULL**; único **(nombre, ambito)**.
- **direccion**: identidad **INTEGER** PK; calle **VARCHAR(255)**, altura **INTEGER**, ciudad **VARCHAR(100)** y provincia **VARCHAR(100)** son obligatorios; los demás datos son opcionales con los largos del diagrama.
- **pedido**: identidad **INTEGER** PK; depósito, dirección, destinatario, peso, volumen, valor declarado, fragilidad, token y fecha de creación obligatorios; el token es único; peso y volumen deben ser mayores a cero, valor declarado y contador de intentos no negativos. **id_entrega_actual** es nullable.
- **historico_estado_pedido**: identidad **INTEGER** PK; pedido y estado son FK obligatorias; fecha de inicio obligatoria; fecha fin nullable y no anterior a fecha inicio. Un índice parcial permite como máximo un historial vigente por pedido (**fecha_fin IS NULL**).
- **comando_aplicado**: identidad **INTEGER** PK; referencias lógicas a parada y entrega, salvo la FK propia a pedido. Parada y entrega deben ser positivas; **(cod_parada, tipo)** es único; índices únicos parciales evitan dos desenlaces para una parada y limitan inicios y entregas exitosas. **ck_comando_aplicado_payload** exige los campos propios de **INTENTO_FALLIDO**, **INICIO_RUTA** o **ENTREGA**.

En **entregas**:

- **direccion**: identidad **INTEGER** PK; calle, altura, ciudad y provincia son obligatorios; los restantes datos y coordenadas son opcionales.
- **deposito**: identidad **INTEGER** PK; FK de dirección obligatoria; nombre obligatorio; activo obligatorio con default **TRUE**.
- **vehiculo**: **cod_matricula VARCHAR(20)** PK; FK de depósito y estado obligatorias; capacidades de peso y volumen obligatorias.
- **entrega**: identidad **INTEGER** PK; FK de matrícula obligatoria; fechas y métricas de ruta nullable.
- **parada**: identidad **INTEGER** PK; FK de entrega y estado obligatorias; pedido y dirección son referencias lógicas; orden obligatorio; métricas, fechas y motivos nullable.
- **historico_estado_entregas**: identidad **INTEGER** PK; FKs de entrega y estado y fecha de inicio obligatorias; fecha fin nullable.

Las migraciones actuales no declaran **UNIQUE** para **(nombre, ambito)** en **entregas.estado** ni para un historial vigente de Entrega. V7 protege la reserva activa por número de pedido y por matrícula canónica. La reserva del vehículo conserva la matrícula original como clave foránea. En **entregas.estado**, la migración V2 tampoco declara **NOT NULL** para nombre y ámbito, aunque las columnas JPA se mapean como obligatorias. Se documenta el DDL efectivo; este documento no corrige migraciones.

## Estados e historial

Pedidos persiste el estado vigente como el registro de **historico_estado_pedido** cuya **fecha_fin** es **NULL**. Entrega hace lo mismo en **historico_estado_entregas**. Parada y Vehículo apuntan directamente al estado vigente mediante **id_estado**. El catálogo se carga en las migraciones V2 de cada esquema.

**EstadoPedido** no es un enum compartido de **llegoya-commons**: Pedidos usa el catálogo persistido con ámbito **PEDIDO**. Los enums **EstadoEntrega**, **EstadoParada** y **EstadoVehiculo** están en **entregas-service**.

## Rastro de esquema

Este documento se contrasta con las clases **@Entity** de **pedidos-service** y **entregas-service** y con las migraciones Flyway de ambos módulos, incluida V7 de Entregas. Las ampliaciones posteriores del esquema son **id_entrega_actual**, el ledger **comando_aplicado**, métricas de ruta, fecha de resolución, motivo de fallo e intención persistida de fallo.
