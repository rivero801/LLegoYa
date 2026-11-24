ALTER TABLE parada
    ADD COLUMN motivo_intento_fallo VARCHAR(1000),
    ADD COLUMN fecha_intento_fallo TIMESTAMPTZ;
