# Datos de demostración local

El repositorio no carga pedidos, depósitos ni vehículos automáticamente: no hay `data.sql`, `import.sql`, perfil demo ni `CommandLineRunner` en los servicios. Flyway crea el esquema y los catálogos de estados. El script opcional [demo-data.sql](../infra/postgres/demo-data.sql) agrega un depósito, un vehículo y dos pedidos listos para planificar.

## Cargar los datos

Primero iniciá la plataforma y esperá a que Pedidos y Entregas terminen las migraciones:

~~~powershell
docker compose up --build -d
docker compose ps
~~~

Luego cargá los datos con el usuario administrador local de PostgreSQL:

~~~powershell
Get-Content -Raw -Encoding utf8 .\infra\postgres\demo-data.sql | docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d llegoya_db
~~~

El script usa IDs `990001` y `990002`, es idempotente para esos IDs y ajusta las secuencias. Si ya hay datos con esos IDs, los conserva. Las direcciones se guardan con coordenadas para que la planificación no dependa de Nominatim; OSRM y Open-Meteo siguen siendo integraciones externas de la planificación y sus errores o condiciones climáticas pueden impedir una ruta.

## Contenido

| Recurso | Valor de demo |
|---|---|
| Depósito `990001` | Colectora exterior de Avenida Circunvalación Agustín Tosco 2750, Córdoba, Córdoba |
| Vehículo `AE123BC` | 1200 kg y 8 m³, estado `DISPONIBLE` |
| Pedidos | `990001` y `990002`, ambos `PENDIENTE`, depósito `990001` |
| Direcciones de entrega | Avenida Rafael Núñez 4541 y 4580, Córdoba, Córdoba |

La dirección del depósito corresponde al Centro Logístico de Córdoba de Correo Argentino ([dirección publicada por Correo Argentino](https://www.correoargentino.com.ar/correo-argentino-inauguro-el-nuevo-centro-logistico-de-cordoba-para-potenciar-la-distribucion-de)); sus coordenadas se fijan junto a la dirección para que la demo no dependa de geocodificación en tiempo de ejecución.

Las alturas de destino también corresponden a direcciones publicadas en Córdoba: [Avenida Rafael Núñez 4541](https://www.sucursales24.com.ar/cordoba-capital/mapfre/av-rafael-nunez-4541-2/) y [Avenida Rafael Núñez 4580](https://www.restaurants10.com/AR/C%C3%B3rdoba/100802359219829/Mercado-de-las-Rosas-Oficial). Las coordenadas se incluyen en el script para permitir que la planificación continúe con Nominatim deshabilitado.

Los tokens de seguimiento son:

- Pedido `990001`: `747902b7c8f10e94d6cb0412b0412a136e21f70699bc16aaa77f4af80dd16d8e`
- Pedido `990002`: `b600f2a7cab633f051bb4cdd177326d90eafc9c783b082c21ef55846e4fc811f`

El seguimiento es público:

~~~text
GET http://localhost:8080/seguimiento/747902b7c8f10e94d6cb0412b0412a136e21f70699bc16aaa77f4af80dd16d8e
~~~

Para planificar los dos pedidos con el vehículo de demo, autenticá la solicitud con un usuario cuyo rol sea `OPERADOR_LOGISTICO` y enviá `POST /entregas`:

~~~json
{
  "idDeposito": 990001,
  "codMatricula": "AE123BC",
  "pedidosIds": [990001, 990002]
}
~~~

La carga de datos no crea usuarios ni roles en Keycloak. Consultá [Keycloak local](../infra/keycloak/README.md) para la configuración de identidad de desarrollo. El uso de la API y sus transiciones está documentado en [estados y transiciones](ESTADOS_Y_TRANSICIONES.md).
