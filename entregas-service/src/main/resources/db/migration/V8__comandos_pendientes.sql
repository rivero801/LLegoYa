CREATE TABLE entregas.comando_pendiente (
    clave varchar(255) PRIMARY KEY,
    cod_parada integer NOT NULL REFERENCES entregas.parada(cod_parada),
    id_entrega integer NOT NULL REFERENCES entregas.entrega(id_entrega),
    nro_pedido integer NOT NULL,
    tipo varchar(255) NOT NULL CHECK (tipo IN ('INICIO', 'ENTREGA', 'FALLO')),
    payload text NOT NULL CHECK (jsonb_typeof(payload::jsonb) = 'object'),
    correlacion varchar(255) NOT NULL,
    fase varchar(255) NOT NULL CHECK (fase IN ('PENDIENTE', 'EN_ENVIO', 'CONFIRMADO', 'REVISION')),
    envios integer NOT NULL CHECK (envios BETWEEN 0 AND 6),
    disponible_desde timestamptz NOT NULL,
    ultimo_http integer,
    error_estado integer,
    error_codigo varchar(255),
    error_mensaje varchar(255),
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (cod_parada, tipo)
);

CREATE UNIQUE INDEX uq_comando_desenlace ON entregas.comando_pendiente (cod_parada)
    WHERE tipo IN ('ENTREGA', 'FALLO');
CREATE INDEX ix_comando_proximo_envio ON entregas.comando_pendiente (disponible_desde, clave)
    WHERE fase IN ('PENDIENTE', 'EN_ENVIO');
CREATE INDEX ix_comando_inicio_entrega ON entregas.comando_pendiente (id_entrega, tipo, fase);
