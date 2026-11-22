-- Extiende el ledger de T18 para hacer idempotentes inicio de ruta y entrega exitosa.
ALTER TABLE comando_aplicado
    ALTER COLUMN motivo DROP NOT NULL,
    ALTER COLUMN fecha_intento DROP NOT NULL,
    ALTER COLUMN cant_intentos_resultado DROP NOT NULL,
    ADD COLUMN fecha_entrega TIMESTAMP WITH TIME ZONE;

ALTER TABLE comando_aplicado
    DROP CONSTRAINT IF EXISTS comando_aplicado_cant_intentos_resultado_check;

ALTER TABLE comando_aplicado
    ADD CONSTRAINT ck_comando_aplicado_payload CHECK (
        (tipo = 'INTENTO_FALLIDO'
            AND motivo IS NOT NULL
            AND fecha_intento IS NOT NULL
            AND fecha_entrega IS NULL
            AND cant_intentos_resultado BETWEEN 1 AND 3)
        OR (tipo = 'INICIO_RUTA'
            AND motivo IS NULL
            AND fecha_intento IS NULL
            AND fecha_entrega IS NULL
            AND cant_intentos_resultado IS NULL)
        OR (tipo = 'ENTREGA'
            AND motivo IS NULL
            AND fecha_intento IS NULL
            AND fecha_entrega IS NOT NULL
            AND cant_intentos_resultado IS NULL)
    );

CREATE UNIQUE INDEX uq_comando_pedido_inicio_entrega
    ON comando_aplicado (nro_pedido, id_entrega)
    WHERE tipo = 'INICIO_RUTA';

CREATE UNIQUE INDEX uq_comando_pedido_entrega_exitosa
    ON comando_aplicado (nro_pedido)
    WHERE tipo = 'ENTREGA';
