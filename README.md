# LlegoYa - Backend de Aplicaciones 2026 (Grupo 75)

Este repositorio aloja el desarrollo del backend de LlegoYa, un sistema de logística y entregas para el Trabajo Práctico Integrador de Backend de Aplicaciones.

El objetivo del sistema es ayudar a una organización a coordinar entregas desde diferentes puntos de distribución hacia destinatarios en una región específica, gestionando capacidades de vehículos y restricciones de pedidos.



## Arquitectura prevista
El proyecto tiene un reactor Maven con tres aplicaciones Spring Boot y una biblioteca compartida. La arquitectura de microservicios prevista incluye los siguientes componentes:

* **Servicio de Pedidos:** Gestiona el ciclo de vida de los pedidos, ABM de órdenes, almacenamiento de datos, control de peso/volumen y estados comerciales.
* **Servicio de Entrega:** Administra la flota de vehículos, restricciones de carga, planificación de despachos y liquidación de resultados tras los viajes.
* **API Gateway:** Funciona como único punto de entrada a los servicios backend, encargándose del enrutamiento y aplicando un filtro de seguridad.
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

El POM raíz agrupa los cuatro módulos y gestiona las versiones de sus dependencias. Las tres aplicaciones tienen arranque y prueba de contexto propios. Las funcionalidades de negocio, el enrutamiento del Gateway y la seguridad forman parte de las tareas siguientes.

| Módulo | Responsabilidad | Puerto local |
|---|---|---|
| `llegoya-commons` | Biblioteca JAR para tipos y utilidades compartidos acordados por el equipo. | — |
| `pedidos-service` | Base MVC del futuro servicio de pedidos, estados y seguimiento. | `8081` |
| `entregas-service` | Base MVC del futuro servicio de flota, planificación y entregas. | `8082` |
| `api-gateway` | Base WebFlux del futuro punto de entrada y enrutamiento. | `8080` |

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

## Keycloak local

El realm de desarrollo y las pruebas de los flujos OIDC se ejecutan de forma independiente. Consultá la [guía de Keycloak](infra/keycloak/README.md) para importarlo y verificar los clientes.

## PostgreSQL local

Para iniciar Pedidos o Entregas con persistencia, levantá PostgreSQL y configurá las credenciales del servicio según la [guía de PostgreSQL](infra/postgres/README.md). Las pruebas de contexto del reactor pueden ejecutarse sin PostgreSQL.


## Contribuir

Consultá la [guía de contribución](CONTRIBUTING.md) para trabajar con ramas, revisiones y la definición de terminado.
