CREATE TABLE IF NOT EXISTS reserva_vehiculo_activa (
    cod_matricula VARCHAR(20) PRIMARY KEY,
    id_entrega INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS reserva_pedido_activa (
    nro_pedido INTEGER PRIMARY KEY,
    id_entrega INTEGER NOT NULL
);

INSERT INTO estado (nombre, ambito) VALUES
    ('DISPONIBLE', 'VEHICULO'),
    ('EN_VIAJE', 'VEHICULO'),
    ('EN_MANTENIMIENTO', 'VEHICULO'),
    ('DE_BAJA', 'VEHICULO'),
    ('PLANIFICADO', 'ENTREGA'),
    ('EN_CURSO', 'ENTREGA'),
    ('FINALIZADO', 'ENTREGA'),
    ('PENDIENTE', 'PARADA'),
    ('ENTREGADA', 'PARADA'),
    ('FALLIDA', 'PARADA');
