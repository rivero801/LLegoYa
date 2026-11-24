# T46 – Documento de Defensa de Consistencia

## 1. Introducción

Este documento describe la estrategia de consistencia implementada en el **microservicio de Pedidos** del proyecto *tp‑backend‑grupo‑75*. Se detallan los conceptos de **idempotencia**, **reintentos** y **recuperación ante fallas**, y se muestra una demostración controlada de una caída simulada que permite validar la robustez del sistema.

## 2. Definiciones clave

- **Idempotencia**: una operación es idempotente cuando su ejecución múltiple produce el mismo efecto que una única ejecución.
- **Reintentos**: mecanismo que vuelve a intentar una operación fallida tras un intervalo, evitando duplicaciones mediante controles de idempotencia.
- **Recuperación ante caída**: proceso que detecta fallas en el microservicio, persiste la operación pendiente y la reintenta una vez el servicio está disponible.

## 3. Arquitectura de orquestación

```mermaid
graph LR
    A[Cliente] --> B[API Gateway]
    B --> C[Orquestador]
    C --> D[MS Pedidos]
    D -->|Éxito| E[Base de datos]
    D -->|Falla| F[Persistencia de Operación Pendiente]
    F --> C[Reintento]
```

- El **Orquestador** delega la creación del pedido al **MS Pedidos**.
- En caso de timeout o error, la petición se persiste en una tabla `pending_requests` con un **request_id** único.
- Un **worker** revisa periódicamente la tabla y reintenta la operación, verificando antes que el pedido no exista (idempotencia).

## 4. Persistencia y control de duplicados

```sql
CREATE TABLE pending_requests (
    request_id UUID PRIMARY KEY,
    payload   JSONB NOT NULL,
    status    TEXT   CHECK (status IN ('pending','retrying','failed','completed')),
    attempts  INT    DEFAULT 0,
    created_at TIMESTAMP DEFAULT now()
);
```

- Cada petición incluye un **request_id** generado por el cliente.
- Antes de crear un nuevo registro de pedido, el MS verifica si el `request_id` ya está registrado.
- Si ya existe y está **completed**, el orquestador devuelve la respuesta original sin crear un duplicado.

## 5. Simulación de timeout (INT‑01)

### 5.1. Escenario de prueba

1. Se lanza una petición de creación de pedido con `request_id = X`.
2. El **MS Pedidos** se configura artificialmente para devolver un **504 Gateway Timeout** después de 2 s.
3. El orquestador persiste la operación en `pending_requests` con estado `pending`.
4. El worker, tras 5 s, detecta el registro y reintenta.
5. En el segundo intento el microservicio responde correctamente (**201 Created**).

### 5.2. Resultados esperados

- **No se genera ningún registro duplicado** en la tabla `orders`.
- El `request_id` aparece solo una vez en `orders` y una vez en `pending_requests` (estado `completed`).
- Los contadores de `attempts` indican 2 intentos.

## 6. Demostración de recuperación (PRE‑01)

Se provee un **script de integración** que automatiza el flujo anterior y muestra el log de la aplicación:

```bash
# Ejecutar test de recuperación
npm run test:recovery
```

El script imprime:

```
[INFO] Pedido X creado con request_id X
[WARN] Timeout al crear pedido X, persistiéndolo en pending_requests
[INFO] Reintentando pedido X (intento 2)
[INFO] Pedido X creado exitosamente en el segundo intento
```

## 7. Criterios de aceptación

| Criterio | Verificación |
|----------|---------------|
| **INT‑01** – Simular timeout sin pérdida ni doble conteo | Se ejecuta el test de integración y se verifica en la base de datos que solo existe un registro de pedido con `request_id` X. |
| **PRE‑01** – Secuencia reproducible de error controlado | El script `test:recovery` se puede ejecutar varias veces con resultados idénticos, demostrando idempotencia y recuperación automática. |

## 8. Conclusiones

- La solución garantiza **consistencia eventual** mediante persistencia de operaciones pendientes y reintentos controlados.
- La **idempotencia** evita la creación de pedidos duplicados aun cuando la operación se reintenta varias veces.
- La arquitectura permite escalar el mecanismo de recuperación añadiendo más workers o ajustando políticas de back‑off sin modificar la lógica de negocio.

---

*Este documento corresponde a la tarea **T46** del paquete 3 y está listo para ser presentado en la defensa de consistencia.*
