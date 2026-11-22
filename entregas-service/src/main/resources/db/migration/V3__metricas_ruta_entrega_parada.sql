ALTER TABLE entrega
    ADD COLUMN distancia_metros DOUBLE PRECISION,
    ADD COLUMN duracion_segundos DOUBLE PRECISION;

ALTER TABLE parada
    ADD COLUMN distancia_tramo_metros DOUBLE PRECISION,
    ADD COLUMN duracion_tramo_segundos DOUBLE PRECISION;
