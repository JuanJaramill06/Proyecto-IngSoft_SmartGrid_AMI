BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS lectura_descartada (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id       TEXT        NOT NULL,
    ts             TEXT        NOT NULL,
    motivo         TEXT        NOT NULL,
    payload        JSONB       NOT NULL,
    descartado_en  TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE alarma ADD COLUMN IF NOT EXISTS normalizada_en TIMESTAMPTZ;

ALTER TABLE alarma DROP CONSTRAINT IF EXISTS alarma_estado_check;
ALTER TABLE alarma ADD CONSTRAINT alarma_estado_check
    CHECK (estado IN ('NUEVA', 'ATENDIDA', 'NORMALIZADA'));

ALTER TABLE alarma DROP CONSTRAINT IF EXISTS alarma_atencion_coherente;
ALTER TABLE alarma ADD CONSTRAINT alarma_atencion_coherente CHECK (
    (estado = 'NUEVA'       AND atendida_por IS NULL     AND atendida_en IS NULL     AND normalizada_en IS NULL) OR
    (estado = 'ATENDIDA'    AND atendida_por IS NOT NULL AND atendida_en IS NOT NULL AND normalizada_en IS NULL) OR
    (estado = 'NORMALIZADA' AND atendida_por IS NOT NULL AND atendida_en IS NOT NULL AND normalizada_en IS NOT NULL));

COMMIT;
