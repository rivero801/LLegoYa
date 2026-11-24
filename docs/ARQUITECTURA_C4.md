# Arquitectura C4 de LlegoYa

Este documento refleja el código y el Docker Compose raíz actuales. Los roles, las rutas y las integraciones se contrastan con **api-gateway**, los controladores de ambos servicios, sus propiedades y **infra/keycloak**.

## C1 — Contexto del sistema

Los actores operativos implementados son el Operador Logístico y el Repartidor. El Cliente/Destinatario consulta el seguimiento público con el token que recibe al crear el pedido. No hay frontend en los módulos Maven ni en el Compose: los actores consumen la API desde un cliente HTTP.

~~~mermaid
flowchart LR
    cliente["Cliente / Destinatario"]
    operador["Operador Logístico"]
    repartidor["Repartidor"]
    sistema["LlegoYa"]

    keycloak["Keycloak 26.8.2<br/>OIDC, JWT, JWKS"]
    geocoder["Nominatim<br/>Geocodificación opcional"]
    osrm["OSRM<br/>Cálculo y orden de ruta"]
    meteo["Open-Meteo<br/>Pronóstico horario"]

    cliente -->|"GET /seguimiento/{token}<br/>HTTP, token en ruta"| sistema
    operador -->|"Gestión y planificación<br/>HTTP REST + JWT"| sistema
    repartidor -->|"Inicio y resolución de recorrido<br/>HTTP REST + JWT"| sistema
    sistema <-->|"OIDC, emisión y validación JWT"| keycloak
    sistema -->|"Geocodificar solo si falta coordenada<br/>y Nominatim está habilitado"| geocoder
    sistema -->|"HTTP REST"| osrm
    sistema -->|"HTTP REST"| meteo
~~~

Nominatim está deshabilitado por defecto en **entregas-service**; requiere configurar una instancia autorizada. Si la dirección ya tiene latitud y longitud, el flujo usa las coordenadas almacenadas. OSRM y Open-Meteo sí tienen URL predeterminada configurable. Keycloak emite tokens funcionales y técnicos; los clientes técnicos de Pedidos y Entregas son identidades de servicio, no actores humanos.

El rol **ADMINISTRADOR** pertenece a la configuración de Keycloak, pero no habilita operaciones de negocio en LlegoYa ni representa un actor de sus flujos de pedidos y entregas.

## C2 — Contenedores

El Compose raíz despliega las tres aplicaciones, Keycloak y un PostgreSQL. La persistencia se separa por esquema y permisos, no por contenedores de base independientes. **llegoya-commons** es un JAR de compilación compartido; no inicia un proceso ni se despliega.

~~~mermaid
flowchart LR
    subgraph usuarios["Actores"]
        cliente["Cliente / Destinatario"]
        operador["Operador Logístico"]
        repartidor["Repartidor"]
    end

    subgraph compose["Docker Compose · red llegoya-net"]
        gateway["api-gateway<br/>Spring Cloud Gateway, WebFlux / Netty<br/>HTTP :8080"]
        pedidos["pedidos-service<br/>Spring Boot MVC<br/>HTTP :8081"]
        entregas["entregas-service<br/>Spring Boot MVC<br/>HTTP :8082"]
        postgres[("PostgreSQL 17.12<br/>llegoya_db<br/>esquemas pedidos y entregas<br/>JDBC :5432")]
        keycloak["Keycloak 26.8.2<br/>OIDC / JWKS<br/>HTTP :8080 interno"]
    end

    subgraph externos["APIs externas"]
        nominatim["Nominatim<br/>opcional, deshabilitado por defecto"]
        osrm["OSRM"]
        meteo["Open-Meteo"]
    end

    commons[["llegoya-commons<br/>biblioteca JAR de compilación"]]

    cliente -->|"HTTP :8080 · GET público"| gateway
    operador -->|"HTTP :8080 · JWT funcional"| gateway
    repartidor -->|"HTTP :8080 · JWT funcional"| gateway
    gateway -->|"HTTP REST + Bearer JWT"| pedidos
    gateway -->|"HTTP REST + Bearer JWT"| entregas
    pedidos -->|"HTTP REST + JWT técnico<br/>GET /depositos/{id}"| entregas
    entregas -->|"HTTP REST + JWT técnico<br/>consultas y comandos"| pedidos
    pedidos -->|"JDBC · rol pedidos_app<br/>esquema pedidos"| postgres
    entregas -->|"JDBC · rol entregas_app<br/>esquema entregas"| postgres
    gateway <-->|"JWKS"| keycloak
    pedidos <-->|"JWKS y Client Credentials"| keycloak
    entregas <-->|"JWKS y Client Credentials"| keycloak
    entregas -.->|"HTTP REST cuando corresponde"| nominatim
    entregas -->|"HTTP REST"| osrm
    entregas -->|"HTTP REST"| meteo
    commons -.->|"Maven dependency"| gateway
    commons -.->|"Maven dependency"| pedidos
    commons -.->|"Maven dependency"| entregas
~~~

### Puertos y protocolos del Compose raíz

| Contenedor | Puerto dentro de Compose | Publicación del Compose raíz |
|---|---:|---|
| **api-gateway** | HTTP **8080** | **GATEWAY_PORT**, por defecto **8080**, publicado al host. |
| **pedidos-service** | HTTP **8081** | No publicado al host; solo en la red interna. |
| **entregas-service** | HTTP **8082** | No publicado al host; solo en la red interna. |
| PostgreSQL | PostgreSQL **5432** | **127.0.0.1:5433** por defecto. |
| Keycloak | HTTP **8080** interno | **127.0.0.1:8083** por defecto. |

El Compose aislado de **infra/postgres** publica PostgreSQL como **127.0.0.1:5432**; no cambia la topología del Compose raíz. En ejecución local fuera de Compose, las aplicaciones usan por defecto los puertos **8081** y **8082**, y el Gateway **8080**.

### Rutas y dependencias

El Gateway permite únicamente las rutas de negocio definidas en su **application.yml**; la consulta interna **GET /pedidos?ids=...** y los PATCH internos de Pedido no se publican por el Gateway. El seguimiento **GET /seguimiento/{token}** sí es público.

Pedidos llama a Entregas para validar que el depósito exista y esté activo. Entregas consulta el lote de pedidos y notifica el inicio, el resultado exitoso o el fallo por HTTP directo entre servicios. Las peticiones internas usan identidades técnicas Keycloak. Ambos servicios se conectan a **llegoya_db** con roles separados y no consultan las tablas del otro esquema.

OSRM, Open-Meteo y la instancia opcional de Nominatim se llaman desde **entregas-service**. Los destinos y el depósito pueden omitir geocodificación si ya incluyen coordenadas.

**docs/ESTADOS_Y_TRANSICIONES.md** documenta el flujo de negocio entre estos contenedores. **docs/DER.md** detalla la propiedad, columnas y claves de las tablas.
