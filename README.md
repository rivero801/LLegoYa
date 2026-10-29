# LlegoYa - Backend de Aplicaciones 2026 (Grupo 75)

Este repositorio contiene la solución backend para el sistema de logística y entregas "LlegoYa", desarrollado como Trabajo Práctico Integrador para la materia Backend de Aplicaciones. 

El sistema permite a una organización coordinar entregas desde diferentes puntos de distribución hacia destinatarios en una región específica, gestionando capacidades de vehículos y restricciones de pedidos.



## Arquitectura del Sistema
El proyecto está construido bajo una arquitectura basada en microservicios con Java y Spring Boot[cite: 10], cumpliendo con los siguientes lineamientos:

* **Servicio de Pedidos:** Gestiona el ciclo de vida de los pedidos, ABM de órdenes, almacenamiento de datos, control de peso/volumen y estados comerciales.
* **Servicio de Entrega:** Administra la flota de vehículos, restricciones de carga, planificación de despachos y liquidación de resultados tras los viajes.
* **API Gateway:** Funciona como único punto de entrada a los servicios backend, encargándose del enrutamiento y aplicando un filtro de seguridad.
* **Seguridad (Identity Provider):** Integración con Keycloak para la autenticación y autorización mediante OpenID Connect (OIDC) y validación de tokens JWT basada en roles.
* **Componente Común (JAR):** Incluye una dependencia Maven reutilizable compartida entre los microservicios funcionales.
* **Persistencia:** Almacenamiento de pedidos, vehículos, despachos y paradas en un DBMS relacional.

## Integraciones Externas
El sistema enriquece sus decisiones consumiendo información de las siguientes APIs públicas:
* **OSRM:** Para calcular distancias, tiempos de viaje y definir el orden óptimo de visita.
* **Nominatim:** Para geocodificar direcciones de texto a coordenadas espaciales.
* **Open-Meteo:** Para consultar el estado del clima en las zonas de entrega.

## Actores del Sistema
* **Operador Logístico:** Carga los pedidos y planifica los despachos.
* **Repartidor:** Registra el resultado de cada entrega (exitosa o fallida).
* **Administrador:** Configura Keycloak y accesos.
* **Destinatario:** Acceso público de consulta para seguimiento.

## Tecnologías Utilizadas
* **Backend:** Java, Spring Boot, Spring Security.
* **Documentación de API:** OpenAPI / Swagger.
* **Autenticación:** Keycloak (OIDC / JWT).
* **Despliegue:** Contenerización de todos los servicios mediante Docker Compose.

## Instalación y Despliegue

1. Clonar el repositorio:
   ```bash
   git clone [https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75.git](https://labsys.frc.utn.edu.ar/gitlab/lopezpelaez413223/tp-backend-grupo-75.git)