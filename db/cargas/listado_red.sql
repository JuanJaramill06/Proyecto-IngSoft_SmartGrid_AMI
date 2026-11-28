-- =============================================================================
-- Carga del listado de red (CUC "Cargar listado red", RF-09, AC-03-5)
--
-- Lee circuitos.csv, transformadores.csv y medidores.csv del dataset, montado
-- SOLO LECTURA en /datos dentro del contenedor de PostgreSQL (RF-40), y los
-- pasa a circuito, transformador y medidor (db/init.sql) con COPY.
--
-- Uso (en el PC del laboratorio, D-25):
--   docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
--       -v ON_ERROR_STOP=1 -f /cargas/listado_red.sql
--
-- Es idempotente: volver a cargarlo actualiza las filas, no las duplica.
-- Todo va en una transaccion: si algo no cuadra, no queda nada a medias.
--
-- Correspondencia CSV -> esquema (el dataset no trae todo lo que pide spec 03):
--   circuitos.circuit_id, nombre, zona       -> circuito (id, nombre, zona)
--   transformadores.transformer_id, circuit_id, latitud, longitud
--                                            -> transformador (id, circuito_id, lat, lon)
--   transformadores.barrio                   -> transformador.nombre (no trae nombre)
--   circuito.zona del circuito               -> transformador.zona (no trae zona)
--   transformadores.macromedidor_id          -> medidor (es_macro = TRUE)
--   medidores.meter_id, transformer_id       -> medidor (es_macro = FALSE)
-- Columnas del CSV sin lugar en el esquema (subestacion_id, tension_nominal_kv,
-- capacidad_kva, tipo_usuario, estrato, lat/lon de medidores) no se cargan.
-- =============================================================================

BEGIN;

SET LOCAL timezone = 'UTC';

-- Tablas de paso con la forma exacta de cada CSV (cabeceras del dataset).
CREATE TEMP TABLE stg_circuito (
    circuit_id          TEXT,
    nombre              TEXT,
    subestacion_id      TEXT,
    zona                TEXT,
    tension_nominal_kv  NUMERIC
) ON COMMIT DROP;

CREATE TEMP TABLE stg_transformador (
    transformer_id   TEXT,
    circuit_id       TEXT,
    macromedidor_id  TEXT,
    capacidad_kva    NUMERIC,
    latitud          DOUBLE PRECISION,
    longitud         DOUBLE PRECISION,
    barrio           TEXT
) ON COMMIT DROP;

CREATE TEMP TABLE stg_medidor (
    meter_id        TEXT,
    transformer_id  TEXT,
    tipo_usuario    TEXT,
    latitud         DOUBLE PRECISION,
    longitud        DOUBLE PRECISION,
    estrato         SMALLINT
) ON COMMIT DROP;

COPY stg_circuito      FROM '/datos/circuitos.csv'       WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');
COPY stg_transformador FROM '/datos/transformadores.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');
COPY stg_medidor       FROM '/datos/medidores.csv'       WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');

-- Orden: circuito -> transformador -> medidor, por las llaves foraneas.
INSERT INTO circuito (id, nombre, zona)
SELECT trim(circuit_id), trim(nombre), trim(zona)
FROM stg_circuito
ON CONFLICT (id) DO UPDATE SET nombre = EXCLUDED.nombre, zona = EXCLUDED.zona;

INSERT INTO transformador (id, nombre, circuito_id, lat, lon, zona)
SELECT trim(t.transformer_id), trim(t.barrio), trim(t.circuit_id), t.latitud, t.longitud, c.zona
FROM stg_transformador t
JOIN circuito c ON c.id = trim(t.circuit_id)
ON CONFLICT (id) DO UPDATE SET nombre = EXCLUDED.nombre, circuito_id = EXCLUDED.circuito_id,
                               lat = EXCLUDED.lat, lon = EXCLUDED.lon, zona = EXCLUDED.zona;

-- El JOIN de arriba omite un transformador cuyo circuito no venia en
-- circuitos.csv; aqui se detecta con un mensaje claro antes de seguir.
DO $$
DECLARE
    huerfanos TEXT := (SELECT string_agg(t.transformer_id || ' -> ' || t.circuit_id, ', ')
                         FROM stg_transformador t
                        WHERE NOT EXISTS (SELECT 1 FROM circuito c WHERE c.id = trim(t.circuit_id)));
BEGIN
    IF huerfanos IS NOT NULL THEN
        RAISE EXCEPTION 'transformadores con circuito inexistente en circuitos.csv: %', huerfanos;
    END IF;
END $$;

INSERT INTO medidor (id, transformer_id, es_macro)
SELECT trim(macromedidor_id), trim(transformer_id), TRUE FROM stg_transformador
UNION ALL
SELECT trim(meter_id), trim(transformer_id), FALSE FROM stg_medidor
ON CONFLICT (id) DO UPDATE SET transformer_id = EXCLUDED.transformer_id, es_macro = EXCLUDED.es_macro;

-- AC-03-5: el listado queda consistente o la transaccion se revierte entera.
-- Las FK ya impiden huerfanos; aqui se verifica lo que una FK no puede.
DO $$
DECLARE
    n_trafo       INTEGER := (SELECT count(*) FROM transformador);
    sin_macro     INTEGER;
    sin_medidores INTEGER;
BEGIN
    SELECT count(*) INTO sin_macro FROM transformador t
     WHERE NOT EXISTS (SELECT 1 FROM medidor m WHERE m.transformer_id = t.id AND m.es_macro);
    IF sin_macro > 0 THEN
        RAISE EXCEPTION '% transformadores sin macromedidor: el balance (spec 06) no los puede calcular', sin_macro;
    END IF;
    SELECT count(*) INTO sin_medidores FROM transformador t
     WHERE NOT EXISTS (SELECT 1 FROM medidor m WHERE m.transformer_id = t.id AND NOT m.es_macro);
    IF sin_medidores > 0 THEN
        RAISE WARNING '% transformadores sin medidores de usuario', sin_medidores;
    END IF;
    RAISE NOTICE 'listado de red cargado: % circuitos, % transformadores, % medidores (% macros)',
        (SELECT count(*) FROM circuito), n_trafo,
        (SELECT count(*) FROM medidor), (SELECT count(*) FROM medidor WHERE es_macro);
END $$;

-- Bitacora de la carga (tabla de spec 03; el listado no tiene filas descartadas:
-- cualquier fila invalida aborta toda la carga).
INSERT INTO carga_historica (archivo, estado, filas_ok, filas_descartadas, fin)
VALUES ('circuitos.csv+transformadores.csv+medidores.csv', 'COMPLETADA',
        (SELECT count(*) FROM stg_circuito) + (SELECT count(*) FROM stg_transformador)
            + (SELECT count(*) FROM stg_medidor),
        0, now());

COMMIT;
