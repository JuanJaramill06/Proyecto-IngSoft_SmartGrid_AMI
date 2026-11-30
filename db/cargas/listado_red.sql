BEGIN;

SET LOCAL timezone = 'UTC';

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

INSERT INTO carga_historica (archivo, estado, filas_ok, filas_descartadas, fin)
VALUES ('circuitos.csv+transformadores.csv+medidores.csv', 'COMPLETADA',
        (SELECT count(*) FROM stg_circuito) + (SELECT count(*) FROM stg_transformador)
            + (SELECT count(*) FROM stg_medidor),
        0, now());

COMMIT;
