-- =============================================================================
-- Migracion para bases ya creadas con el init.sql anterior (estado NUEVA/ATENDIDA):
-- agrega el estado NORMALIZADA y la columna normalizada_en (R15, CUC S-05).
-- Una base nueva no la necesita (init.sql ya trae el esquema completo).
--
--   docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
--       -v ON_ERROR_STOP=1 -f /cargas/migrar_alarma_normalizada.sql
--
-- Idempotente: se puede correr de nuevo sin efecto.
-- =============================================================================

BEGIN;

-- Tambien pone al dia bases creadas antes de e8f33e1: pgcrypto (scripts/crear-usuario.sh y
-- humo.sh crean usuarios con crypt/gen_salt) y la dead-letter durable del consumidor.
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
