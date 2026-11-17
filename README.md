# LlegoYa - Backend de Aplicaciones 2026 (Grupo 75)

Este repositorio aloja el desarrollo del backend de LlegoYa, un sistema de logística y entregas para el Trabajo Práctico Integrador de Backend de Aplicaciones.

El objetivo del sistema es ayudar a una organización a coordinar entregas desde diferentes puntos de distribución hacia destinatarios en una región específica, gestionando capacidades de vehículos y restricciones de pedidos.



## Arquitectura prevista
El proyecto parte de una aplicación Spring Boot inicial. La arquitectura de microservicios prevista incluye los siguientes componentes:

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

## Contribuir

Consultá la [guía de contribución](CONTRIBUTING.md) para trabajar con ramas, revisiones y la definición de terminado.
