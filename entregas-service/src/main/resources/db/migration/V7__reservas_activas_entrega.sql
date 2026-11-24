-- La matrícula se canoniza como hace VehiculoService: sin espacios extremos y en mayúsculas.
-- No se puede crear el índice si datos heredados representan el mismo vehículo dos veces.
-- String.trim() elimina U+0000..U+0020 en los extremos. PostgreSQL no admite U+0000.
-- Las letras ASCII de la matrícula se convierten sin depender del locale.
CREATE FUNCTION matricula_canonica(text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT translate(regexp_replace($1 COLLATE "C", '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g'),
                     'abcdefghijklmnopqrstuvwxyz', 'ABCDEFGHIJKLMNOPQRSTUVWXYZ')
$$;

DO $validar_matriculas$
DECLARE
    cantidad BIGINT;
    primera_matricula VARCHAR(20);
BEGIN
    SELECT COUNT(*), MIN(matricula_canonica)
    INTO cantidad, primera_matricula
    FROM (
        SELECT matricula_canonica(cod_matricula) AS matricula_canonica
        FROM vehiculo
        GROUP BY matricula_canonica(cod_matricula)
        HAVING COUNT(*) > 1
    ) duplicados;

    IF cantidad > 0 THEN
        RAISE EXCEPTION USING
            ERRCODE = 'P0001',
            MESSAGE = 'V7: existen vehículos con la misma matrícula canónica.',
            DETAIL = format('Cantidad: %s. Primera matrícula canónica afectada: %s.', cantidad, primera_matricula),
            HINT = 'Consolidar las matrículas equivalentes y sus referencias antes de reintentar V7.';
    END IF;
END;
$validar_matriculas$;

CREATE UNIQUE INDEX uk_vehiculo_matricula_canonica
    ON vehiculo (matricula_canonica(cod_matricula));

CREATE TABLE reserva_vehiculo_activa (
    cod_matricula VARCHAR(20) NOT NULL REFERENCES vehiculo(cod_matricula),
    matricula_canonica text GENERATED ALWAYS AS (matricula_canonica(cod_matricula)) STORED
        CONSTRAINT pk_reserva_vehiculo_activa PRIMARY KEY,
    id_entrega INT NOT NULL REFERENCES entrega(id_entrega)
);

CREATE TABLE reserva_pedido_activa (
    nro_pedido INT CONSTRAINT pk_reserva_pedido_activa PRIMARY KEY,
    id_entrega INT NOT NULL REFERENCES entrega(id_entrega)
);

CREATE INDEX idx_reserva_vehiculo_activa_entrega ON reserva_vehiculo_activa(id_entrega);
CREATE INDEX idx_reserva_pedido_activa_entrega ON reserva_pedido_activa(id_entrega);

-- VehiculoService en main considera activa una entrega iniciada, sin fin y sin historial.
-- Requiere sanear el historial antes de que las consultas vigentes y las reservas puedan protegerla.
DO $validar_entregas$
DECLARE
    cantidad BIGINT;
    primera_entrega INT;
BEGIN
    SELECT COUNT(*), MIN(e.id_entrega)
    INTO cantidad, primera_entrega
    FROM entrega e
    WHERE e.fecha_inicio IS NOT NULL AND e.fecha_fin IS NULL
      AND NOT EXISTS (
          SELECT 1 FROM historico_estado_entregas h WHERE h.id_entrega = e.id_entrega
      );

    IF cantidad > 0 THEN
        RAISE EXCEPTION USING
            ERRCODE = 'P0001',
            MESSAGE = 'V7: existen entregas iniciadas sin fecha de fin y sin historial.',
            DETAIL = format('Cantidad: %s. Menor id_entrega afectado: %s.', cantidad, primera_entrega),
            HINT = 'Reconciliar el estado e historial de estas entregas antes de reintentar V7.';
    END IF;
END;
$validar_entregas$;

-- Para entregas con historial, usar el mismo criterio de asignación activa que T28.
-- La unicidad detiene la migración si ya hay recursos duplicados en entregas activas.
INSERT INTO reserva_vehiculo_activa (cod_matricula, id_entrega)
SELECT e.cod_matricula, e.id_entrega
FROM entrega e
WHERE EXISTS (
    SELECT 1 FROM historico_estado_entregas h JOIN estado s ON s.id_estado = h.id_estado
    WHERE h.id_entrega = e.id_entrega AND h.fecha_fin IS NULL
      AND UPPER(s.nombre) IN ('PLANIFICADO', 'EN_CURSO')
);

INSERT INTO reserva_pedido_activa (nro_pedido, id_entrega)
SELECT p.nro_pedido, p.id_entrega
FROM parada p JOIN reserva_vehiculo_activa r ON r.id_entrega = p.id_entrega;
