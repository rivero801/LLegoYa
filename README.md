# LlegoYa - Backend de Aplicaciones 2026 (Grupo 75)

Este repositorio aloja el desarrollo del backend de LlegoYa, un sistema de logística y entregas para el Trabajo Práctico Integrador de Backend de Aplicaciones.

El objetivo del sistema es ayudar a una organización a coordinar entregas desde diferentes puntos de distribución hacia destinatarios en una región específica, gestionando capacidades de vehículos y restricciones de pedidos.



## Arquitectura prevista
El proyecto tiene un reactor Maven con tres aplicaciones Spring Boot y una biblioteca compartida. La arquitectura de microservicios prevista incluye los siguientes componentes:

* **Servicio de Pedidos:** Gestiona el ciclo de vida de los pedidos, ABM de órdenes, almacenamiento de datos, control de peso/volumen y estados comerciales.
* **Servicio de Entrega:** Administra la flota de vehículos, restricciones de carga, planificación de despachos y liquidación de resultados tras los viajes.
* **API Gateway:** Punto de entrada previsto para el tráfico externo del backend, con enrutamiento explícito. La seguridad se incorpora en T12.
* **Seguridad (Identity Provider):** Integración con Keycloak para la autenticación y autorización mediante OpenID Connect (OIDC) y validación de tokens JWT basada en roles.
* **Componente Común (JAR):** Incluye una dependencia Maven reutilizable compartida entre los microservicios funcionales.
* **Persistencia:** Almacenamiento de pedidos, vehículos, despachos y paradas en un DBMS relacional.

## Integraciones externas previstas
El sistema prevé consumir información de las siguientes APIs públicas:
* **OSRM:** Para calcular distancias, tiempos de viaje y definir el orden óptimo de visita.
* **Nominatim:** Para geocodificar direcciones de texto a coordenadas espaciales.
* **Open-Meteo:** Para consultar el estado del clima en las zonas de entrega.

## Actores del Sistema
* **Operador Logístico:** Carga los pedidos y planifica los despachos.
* **Repartidor:** Registra el resultado de cada entrega (exitosa o fallida).
* **Administrador:** Configura Keycloak y accesos.
* **Destinatario:** Acceso público de consulta para seguimiento.

## Tecnologías del proyecto
* **Base actual:** Java y Spring Boot.
* **Documentación de API prevista:** OpenAPI / Swagger.
* **Autenticación prevista:** Spring Security y Keycloak (OIDC / JWT).
* **Despliegue previsto:** Docker Compose.

## Instalación y Despliegue

1. Clonar el repositorio:
   ```bash
   git clone https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75.git
   ```

## Módulos y desarrollo local

El POM raíz agrupa los cuatro módulos y gestiona las versiones de sus dependencias. Las tres aplicaciones tienen arranque y prueba de contexto propios. Las funcionalidades de negocio y la seguridad se incorporan en tareas posteriores.

| Módulo | Responsabilidad | Puerto local |
|---|---|---|
| `llegoya-commons` | Biblioteca JAR para tipos y utilidades compartidos acordados por el equipo. | — |
| `pedidos-service` | Base MVC del futuro servicio de pedidos, estados y seguimiento. | `8081` |
| `entregas-service` | Base MVC del futuro servicio de flota, planificación y entregas. | `8082` |
| `api-gateway` | Punto de entrada WebFlux con enrutamiento explícito. | `8080` |

Instalá Git y el JDK 25. Los comandos usan el Maven Wrapper de la raíz y requieren acceso a Maven Central para la primera descarga.

Compilá, ejecutá las pruebas y empaquetá todos los módulos desde la raíz:

```powershell
.\mvnw.cmd clean verify
```

Para ejecutar solo las pruebas de Pedidos y de sus dependencias dentro del reactor:

```powershell
.\mvnw.cmd -pl pedidos-service -am test
```

Después de `verify`, ejecutá cada aplicación en una terminal propia:

```powershell
java -jar pedidos-service/target/pedidos-service-0.0.1-SNAPSHOT.jar
java -jar entregas-service/target/entregas-service-0.0.1-SNAPSHOT.jar
java -jar api-gateway/target/api-gateway-0.0.1-SNAPSHOT.jar
```

En Linux, usá `sh mvnw` en lugar de `.\mvnw.cmd`. Pedidos y Entregas publican su documento OpenAPI en `/v3/api-docs` y Swagger UI en `/swagger-ui.html` en sus respectivos puertos.

## API Gateway

El Gateway WebFlux arranca en el puerto `8080` sin iniciar Pedidos, Entregas ni Keycloak. Toda solicitud a una ruta sin definir recibe HTTP `404` desde el Gateway.

T04 ya definió los contratos REST en `docs/CONTRATOS_INTERNOS.md` y `docs/MATRIZ_Y_SEGURIDAD.md`. En el `main` auditado (`758cf46`), Pedidos y Entregas todavía carecen de controladores de negocio. La configuración de producción mantiene `routes: []` y el descubrimiento automático desactivado. Para habilitar el reenvío real, primero deben existir los controladores y el equipo debe acordar el prefijo externo definitivo. Cada operación se declarará por destino, método HTTP y path permitido. Swagger, OpenAPI, Actuator y los comandos internos de Pedidos quedan fuera de la lista.

| Variable | Destino local por defecto | Ejemplo en Docker Compose |
|---|---|---|
| `PEDIDOS_BASE_URL` | `http://127.0.0.1:8081` | `http://pedidos-service:8081` |
| `ENTREGAS_BASE_URL` | `http://127.0.0.1:8082` | `http://entregas-service:8082` |

Al definir una ruta de Pedidos o Entregas, su URI debe referenciar respectivamente `llegoya.gateway.pedidos-base-url` y `llegoya.gateway.entregas-base-url`. El tiempo máximo de conexión es de 1000 ms y el de espera de respuesta es de 5 segundos. El vencimiento de la espera de respuesta devuelve HTTP `504`. Una conexión rechazada se informa con un `5xx`.

Para verificar el Gateway y generar su JAR desde la raíz:

```powershell
.\mvnw.cmd -pl api-gateway -am test
.\mvnw.cmd -pl api-gateway -am package
java -jar api-gateway/target/api-gateway-0.0.1-SNAPSHOT.jar
```

Las pruebas del Gateway usan dos servidores HTTP simulados en puertos dinámicos. El perfil `routing-test` habilita rutas de prueba, incluidas `POST /pedidos` y `POST /entregas` de T04, para comprobar el reenvío. Con ese mismo perfil se comprueba que los tres `PATCH` internos de Pedidos devuelven `404` sin contactar a ningún simulador. El perfil se carga desde `src/test/resources` y queda fuera del JAR.

Al integrar el MR !6 de Commons, conservá las pruebas HTTP de T10 y la comprobación de disponibilidad de los tipos de Commons. Esa comprobación puede quedar en una clase de prueba aparte para evitar duplicar las pruebas de arranque. Verificá que el Gateway siga arrancando en Netty y que Spring MVC quede fuera de su classpath.

La lista controla qué tráfico reenvía el Gateway. T12 cubre JWT, roles y protección de los servicios. T36 debe publicar solo el puerto del Gateway para el tráfico externo del backend y mantener los puertos de Pedidos y Entregas en la red de Compose. Durante el desarrollo local, el acceso directo a `8081` y `8082` depende de cómo se inicien los servicios y de la red.

## Keycloak local

El realm de desarrollo y las pruebas de los flujos OIDC se ejecutan de forma independiente. Consultá la [guía de Keycloak](infra/keycloak/README.md) para importarlo y verificar los clientes.

## PostgreSQL local

Para iniciar Pedidos o Entregas con persistencia, levantá PostgreSQL y configurá las credenciales del servicio según la [guía de PostgreSQL](infra/postgres/README.md). Las pruebas de contexto del reactor pueden ejecutarse sin PostgreSQL.


## Contribuir

Consultá la [guía de contribución](CONTRIBUTING.md) para trabajar con ramas, revisiones y la definición de terminado.
