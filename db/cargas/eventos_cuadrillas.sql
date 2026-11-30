BEGIN;

SET LOCAL timezone = 'UTC';

CREATE TEMP TABLE stg_cuadrilla (
    id_reporte       TEXT,
    fecha_hora       TEXT,
    tecnico_id       TEXT,
    transformer_id   TEXT,
    meter_id         TEXT,
    tipo_evento      TEXT,
    prioridad        TEXT,
    estado_atencion  TEXT
) ON COMMIT DROP;

COPY stg_cuadrilla FROM '/datos/eventos_cuadrillas.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');

CREATE TEMP TABLE mapeo_tipo_evento (
    prioridad    SMALLINT PRIMARY KEY,
    patron       TEXT NOT NULL,
    event_code   TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO mapeo_tipo_evento VALUES
    (1, 'derivaci|bypass|sello|bornera|adulter|acometida|manipul|fraude', 'TAMPER_ALARM'),
    (2, 'sobrecarga|overload',                                            'OVERLOAD'),
    (3, 'fusible|corte|sin servicio|apag',                                'LAST_GASP'),
    (4, 'tensi[oó]n baja|baja tensi[oó]n|ca[ií]da de tensi[oó]n|sag',     'VOLTAGE_SAG');

CREATE TEMP TABLE cuadrilla_normalizada ON COMMIT DROP AS
SELECT s.*,
       regexp_replace(trim(s.meter_id), '^MACRO-T(\d{3})$', 'MACRO-T-\1') AS meter_id_norm,
       trim(s.transformer_id)                                               AS transformer_id_norm,
       (SELECT m.event_code FROM mapeo_tipo_evento m
         WHERE s.tipo_evento ~* m.patron ORDER BY m.prioridad LIMIT 1)      AS event_code,
       CASE WHEN s.fecha_hora ~ '^\d{4}-\d{2}-\d{2} \d{2}:\d{2}(:\d{2})?$'
            THEN s.fecha_hora::timestamptz END                               AS ts
FROM stg_cuadrilla s;

CREATE TEMP TABLE cuadrilla_valida ON COMMIT DROP AS
SELECT n.*
FROM cuadrilla_normalizada n
WHERE n.meter_id_norm ~ '^(SM-\d{4}|MACRO-T-\d{3}|TERM-\d{3})$'
  AND n.ts IS NOT NULL
  AND EXISTS (SELECT 1 FROM transformador t WHERE t.id = n.transformer_id_norm)
  AND EXISTS (SELECT 1 FROM catalogo_evento c WHERE c.codigo = n.event_code AND c.activo)
  AND (n.event_code <> 'OVERLOAD' OR n.meter_id_norm LIKE 'MACRO-T-%');

INSERT INTO evento (meter_id, transformer_id, ts, event_code, origen, descripcion)
SELECT meter_id_norm, transformer_id_norm, ts, event_code, 'CUADRILLA',
       format('%s | %s | prioridad %s | %s | %s',
              id_reporte, tipo_evento, prioridad, estado_atencion, tecnico_id)
FROM cuadrilla_valida
ON CONFLICT ON CONSTRAINT evento_unico DO NOTHING;

DO $$
DECLARE r RECORD;
BEGIN
    FOR r IN
        SELECT n.id_reporte,
               CASE WHEN n.meter_id_norm !~ '^(SM-\d{4}|MACRO-T-\d{3}|TERM-\d{3})$' THEN 'meter_id invalido: ' || n.meter_id
                    WHEN n.ts IS NULL THEN 'fecha_hora invalida: ' || n.fecha_hora
                    WHEN NOT EXISTS (SELECT 1 FROM transformador t WHERE t.id = n.transformer_id_norm)
                         THEN 'transformador inexistente: ' || n.transformer_id
                    WHEN n.event_code = 'OVERLOAD' THEN 'OVERLOAD en un medidor que no es macro: ' || n.meter_id
                    ELSE 'tipo_evento sin codigo activo del catalogo: ' || n.tipo_evento END AS motivo
        FROM cuadrilla_normalizada n
        WHERE NOT EXISTS (SELECT 1 FROM cuadrilla_valida v WHERE v.id_reporte IS NOT DISTINCT FROM n.id_reporte)
    LOOP
        RAISE WARNING 'reporte % descartado: %', r.id_reporte, r.motivo;
    END LOOP;
    RAISE NOTICE 'eventos de cuadrilla: % leidos, % validos, % descartados',
        (SELECT count(*) FROM stg_cuadrilla), (SELECT count(*) FROM cuadrilla_valida),
        (SELECT count(*) FROM stg_cuadrilla) - (SELECT count(*) FROM cuadrilla_valida);
END $$;

INSERT INTO carga_historica (archivo, estado, filas_ok, filas_descartadas, fin)
VALUES ('eventos_cuadrillas.csv', 'COMPLETADA',
        (SELECT count(*) FROM cuadrilla_valida),
        (SELECT count(*) FROM stg_cuadrilla) - (SELECT count(*) FROM cuadrilla_valida),
        now());

COMMIT;
