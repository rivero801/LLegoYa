-- Datos T43 para la demostración local. Ejecutar una vez aplicadas las
-- migraciones de pedidos-service y entregas-service.
-- IDs altos reservados para demo; las secuencias se ajustan al final.
BEGIN;

INSERT INTO entregas.direccion (
    id_direccion, calle, altura, barrio, ciudad, provincia, codigo_postal,
    longitud, latitud
) VALUES
    (990001, 'Colectora exterior de Avenida Circunvalación Agustín Tosco', 2750,
     NULL, 'Córdoba', 'Córdoba', 'X5014', -64.21419, -31.33125)
ON CONFLICT (id_direccion) DO NOTHING;

INSERT INTO entregas.deposito (id_deposito, id_direccion, nombre, activo)
VALUES (990001, 990001, 'Depósito demo Córdoba', TRUE)
ON CONFLICT (id_deposito) DO NOTHING;

INSERT INTO entregas.vehiculo (
    cod_matricula, id_deposito, id_estado, capacidad_peso, capacidad_volumen
)
SELECT 'AE123BC', 990001, e.id_estado, 1200.0, 8.0
FROM entregas.estado e
WHERE e.nombre = 'DISPONIBLE' AND e.ambito = 'VEHICULO'
ON CONFLICT (cod_matricula) DO NOTHING;

INSERT INTO pedidos.direccion (
    id_direccion, calle, altura, barrio, ciudad, provincia, codigo_postal,
    longitud, latitud
) VALUES
    (990001, 'Avenida Rafael Núñez', 4541, 'Cerro de las Rosas', 'Córdoba', 'Córdoba', 'X5009', -64.2345, -31.3662),
    (990002, 'Avenida Rafael Núñez', 4580, 'Cerro de las Rosas', 'Córdoba', 'Córdoba', 'X5009', -64.2342, -31.3659)
ON CONFLICT (id_direccion) DO NOTHING;

INSERT INTO pedidos.pedido (
    nro_pedido, id_deposito, id_direccion, destinatario, peso, volumen,
    valor_declarado, es_fragil, token_seguimiento, fecha_creacion,
    cant_intentos_fallidos
) VALUES
    (990001, 990001, 990001, 'Destinatario demo 01', 12.5, 0.08, 35000.0, TRUE,
     '747902b7c8f10e94d6cb0412b0412a136e21f70699bc16aaa77f4af80dd16d8e', CURRENT_TIMESTAMP, 0),
    (990002, 990001, 990002, 'Destinatario demo 02', 8.0, 0.05, 18000.0, FALSE,
     'b600f2a7cab633f051bb4cdd177326d90eafc9c783b082c21ef55846e4fc811f', CURRENT_TIMESTAMP, 0)
ON CONFLICT DO NOTHING;

INSERT INTO pedidos.historico_estado_pedido (
    id_historico_estado, nro_pedido, id_estado, fecha_inicio, fecha_fin
)
SELECT 990001, 990001, e.id_estado, CURRENT_TIMESTAMP, NULL
FROM pedidos.estado e
WHERE e.nombre = 'PENDIENTE' AND e.ambito = 'PEDIDO'
ON CONFLICT DO NOTHING;

INSERT INTO pedidos.historico_estado_pedido (
    id_historico_estado, nro_pedido, id_estado, fecha_inicio, fecha_fin
)
SELECT 990002, 990002, e.id_estado, CURRENT_TIMESTAMP, NULL
FROM pedidos.estado e
WHERE e.nombre = 'PENDIENTE' AND e.ambito = 'PEDIDO'
ON CONFLICT DO NOTHING;

SELECT setval(pg_get_serial_sequence('entregas.direccion', 'id_direccion'),
              GREATEST(COALESCE(MAX(id_direccion), 1), 1)) FROM entregas.direccion;
SELECT setval(pg_get_serial_sequence('entregas.deposito', 'id_deposito'),
              GREATEST(COALESCE(MAX(id_deposito), 1), 1)) FROM entregas.deposito;
SELECT setval(pg_get_serial_sequence('pedidos.direccion', 'id_direccion'),
              GREATEST(COALESCE(MAX(id_direccion), 1), 1)) FROM pedidos.direccion;
SELECT setval(pg_get_serial_sequence('pedidos.pedido', 'nro_pedido'),
              GREATEST(COALESCE(MAX(nro_pedido), 1), 1)) FROM pedidos.pedido;
SELECT setval(pg_get_serial_sequence('pedidos.historico_estado_pedido', 'id_historico_estado'),
              GREATEST(COALESCE(MAX(id_historico_estado), 1), 1)) FROM pedidos.historico_estado_pedido;

COMMIT;
