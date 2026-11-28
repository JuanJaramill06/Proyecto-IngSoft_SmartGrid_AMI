-- =============================================================================
-- Smart Grid AMI - esquema PostgreSQL 16 (docs/specs/03-base-de-datos.md)
--
-- AC-03-1: este script crea todo desde cero sin errores. Se monta en
-- /docker-entrypoint-initdb.d de la imagen postgres:16, que lo ejecuta una sola
-- vez al crear el volumen (con psql -v ON_ERROR_STOP=1, se detiene en el primer
-- error). Es el mismo esquema para monolito y distribuido. Solo usa SQL estandar,
-- sin metacomandos de psql, para poder ejecutarlo tambien desde pruebas JDBC.
--
-- Convenciones:
--   * Marcas de tiempo en TIMESTAMPTZ y sesion en UTC (RNF-05). El dominio usa
--     java.time.Instant (nucleo/dominio/Datagrama), que se mapea 1:1.
--   * Identificadores como TEXT con el formato del contrato (spec 01).
--   * Sin ORM: los repositorios de nucleo/persistencia usan JDBC directo.
-- =============================================================================

SET client_encoding = 'UTF8';
SET timezone = 'UTC';

-- -----------------------------------------------------------------------------
-- 1. Topologia de la red (CUC "Cargar listado red", RF-09)
--    circuito 1..* transformador 1..* medidor
--    Se carga con COPY (ver db/cargas/), por eso no hay columnas autogeneradas.
-- -----------------------------------------------------------------------------

CREATE TABLE circuito (
    id      TEXT PRIMARY KEY,
    nombre  TEXT NOT NULL,
    zona    TEXT NOT NULL
);

CREATE TABLE transformador (
    id           TEXT PRIMARY KEY CHECK (id ~ '^T-\d{3}$'),
    nombre       TEXT NOT NULL,
    circuito_id  TEXT NOT NULL REFERENCES circuito (id),
    lat          DOUBLE PRECISION CHECK (lat BETWEEN -90 AND 90),
    lon          DOUBLE PRECISION CHECK (lon BETWEEN -180 AND 180),
    zona         TEXT NOT NULL
);

-- Solo medidores fijos: SM-xxxx y MACRO-T-xxx. Las terminales de campo (TERM-xxx)
-- no tienen transformador propio y no se registran aqui (spec 01).
CREATE TABLE medidor (
    id              TEXT PRIMARY KEY
                    CHECK (id ~ '^SM-\d{4}$' OR id ~ '^MACRO-T-\d{3}$'),
    transformer_id  TEXT NOT NULL REFERENCES transformador (id),
    es_macro        BOOLEAN NOT NULL,
    CONSTRAINT medidor_macro_coherente CHECK (es_macro = (id LIKE 'MACRO-T-%'))
);

-- Un transformador tiene a lo sumo un macromedidor (el balance de spec 06 lo asume).
CREATE UNIQUE INDEX medidor_un_macro_por_transformador
    ON medidor (transformer_id) WHERE es_macro;

-- Consultas del analisis: medidores de un transformador.
CREATE INDEX medidor_por_transformador ON medidor (transformer_id);
CREATE INDEX transformador_por_circuito ON transformador (circuito_id);

-- -----------------------------------------------------------------------------
-- 2. Catalogo de eventos (spec 01, CUC "Administrar lista de eventos", RF-33)
--    Es la fuente de nucleo/dominio/CatalogoEventos: cada servicio lo lee al
--    arrancar y al recibir un cambio, sin reiniciar.
-- -----------------------------------------------------------------------------

CREATE TABLE catalogo_evento (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z0-9_]*$'),
    descripcion  TEXT NOT NULL,
    es_critico   BOOLEAN NOT NULL DEFAULT FALSE,
    activo       BOOLEAN NOT NULL DEFAULT TRUE,
    -- Mismo invariante que CatalogoEventos.de(): todo critico esta activo.
    CONSTRAINT catalogo_critico_activo CHECK (activo OR NOT es_critico),
    -- NORMAL es la lectura ordinaria: siempre activa y nunca critica.
    CONSTRAINT catalogo_normal_fijo CHECK (codigo <> 'NORMAL' OR (activo AND NOT es_critico))
);

-- Valores iniciales = CatalogoEventos.porDefecto() (EVENTOS_POR_DEFECTO / CRITICOS_POR_DEFECTO).
INSERT INTO catalogo_evento (codigo, descripcion, es_critico) VALUES
    ('NORMAL',       'Lectura ordinaria sin evento',                    FALSE),
    ('VOLTAGE_SAG',  'Caida de tension',                                FALSE),
    ('OVERLOAD',     'Sobrecarga del transformador (solo macromedidor)', TRUE),
    ('TAMPER_ALARM', 'Manipulacion del medidor (posible hurto)',        TRUE),
    ('LAST_GASP',    'Ultimo aviso antes de perder alimentacion',       TRUE);

-- -----------------------------------------------------------------------------
-- 3. Serie de tiempo de lecturas (CUC "Persistir datagramas", RF-02, RF-06, RF-08)
--    Particionada por RANGE de ts, una particion por mes de 2025 (D-06): cada
--    tarea del analisis y cada carga mensual toca una sola particion.
--    RF-08: el unico indice es la PK; el HDD penaliza indices extra en la carga.
--    Sin FK ni CHECK: el Validador (nucleo) ya filtra cada datagrama y una FK
--    por fila sobre ~757 M lecturas encareceria la carga sin aportar nada.
--    Las columnas usan los nombres del contrato JSON (spec 01), no los del CSV.
-- -----------------------------------------------------------------------------

CREATE TABLE lectura (
    meter_id        TEXT             NOT NULL,
    transformer_id  TEXT             NOT NULL,
    ts              TIMESTAMPTZ      NOT NULL,
    voltage_rms     DOUBLE PRECISION NOT NULL,
    active_power    DOUBLE PRECISION NOT NULL,
    cumulative_kwh  DOUBLE PRECISION NOT NULL,
    event_code      TEXT             NOT NULL,
    -- RF-02: idempotencia; los repositorios insertan con ON CONFLICT DO NOTHING.
    PRIMARY KEY (meter_id, ts)
) PARTITION BY RANGE (ts);

CREATE TABLE lectura_2025_01 PARTITION OF lectura FOR VALUES FROM ('2025-01-01 00:00:00+00') TO ('2025-02-01 00:00:00+00');
CREATE TABLE lectura_2025_02 PARTITION OF lectura FOR VALUES FROM ('2025-02-01 00:00:00+00') TO ('2025-03-01 00:00:00+00');
CREATE TABLE lectura_2025_03 PARTITION OF lectura FOR VALUES FROM ('2025-03-01 00:00:00+00') TO ('2025-04-01 00:00:00+00');
CREATE TABLE lectura_2025_04 PARTITION OF lectura FOR VALUES FROM ('2025-04-01 00:00:00+00') TO ('2025-05-01 00:00:00+00');
CREATE TABLE lectura_2025_05 PARTITION OF lectura FOR VALUES FROM ('2025-05-01 00:00:00+00') TO ('2025-06-01 00:00:00+00');
CREATE TABLE lectura_2025_06 PARTITION OF lectura FOR VALUES FROM ('2025-06-01 00:00:00+00') TO ('2025-07-01 00:00:00+00');
CREATE TABLE lectura_2025_07 PARTITION OF lectura FOR VALUES FROM ('2025-07-01 00:00:00+00') TO ('2025-08-01 00:00:00+00');
CREATE TABLE lectura_2025_08 PARTITION OF lectura FOR VALUES FROM ('2025-08-01 00:00:00+00') TO ('2025-09-01 00:00:00+00');
CREATE TABLE lectura_2025_09 PARTITION OF lectura FOR VALUES FROM ('2025-09-01 00:00:00+00') TO ('2025-10-01 00:00:00+00');
CREATE TABLE lectura_2025_10 PARTITION OF lectura FOR VALUES FROM ('2025-10-01 00:00:00+00') TO ('2025-11-01 00:00:00+00');
CREATE TABLE lectura_2025_11 PARTITION OF lectura FOR VALUES FROM ('2025-11-01 00:00:00+00') TO ('2025-12-01 00:00:00+00');
CREATE TABLE lectura_2025_12 PARTITION OF lectura FOR VALUES FROM ('2025-12-01 00:00:00+00') TO ('2026-01-01 00:00:00+00');

-- Lecturas fuera de 2025 (p. ej. datos sinteticos del simulador con la fecha
-- actual): sin esta particion el INSERT fallaria. El analisis anual no la lee.
CREATE TABLE lectura_fuera_de_rango PARTITION OF lectura DEFAULT;

-- -----------------------------------------------------------------------------
-- 4. Eventos (CUC "Registrar evento" / "Persistir eventos", RF-34)
--    Solo eventos distintos de NORMAL, de telemetria, terminales o cuadrillas.
-- -----------------------------------------------------------------------------

CREATE TABLE evento (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id        TEXT        NOT NULL,
    transformer_id  TEXT        NOT NULL REFERENCES transformador (id),
    ts              TIMESTAMPTZ NOT NULL,
    event_code      TEXT        NOT NULL REFERENCES catalogo_evento (codigo),
    origen          TEXT        NOT NULL CHECK (origen IN ('TELEMETRIA', 'TERMINAL', 'CUADRILLA')),
    descripcion     TEXT,
    CONSTRAINT evento_no_normal CHECK (event_code <> 'NORMAL'),
    -- Un reintento del mismo evento no lo duplica (ON CONFLICT DO NOTHING).
    CONSTRAINT evento_unico UNIQUE (meter_id, ts, event_code, origen)
);

CREATE INDEX evento_por_transformador ON evento (transformer_id, ts);

-- -----------------------------------------------------------------------------
-- 5. Estado de la red (CUC "Actualizar estado", RF-35b)
--    Una fila por entidad; se actualiza con upsert al llegar datagramas y alarmas.
--    Alimenta el panel por zona y el mapa.
-- -----------------------------------------------------------------------------

CREATE TABLE estado_red (
    entidad_tipo  TEXT        NOT NULL CHECK (entidad_tipo IN ('MEDIDOR', 'TRANSFORMADOR', 'CIRCUITO')),
    entidad_id    TEXT        NOT NULL,
    estado        TEXT        NOT NULL CHECK (estado IN ('NORMAL', 'ALERTA', 'CRITICO')),
    ultimo_ts     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (entidad_tipo, entidad_id)
);
