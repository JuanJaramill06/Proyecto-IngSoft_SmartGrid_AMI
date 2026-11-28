-- =============================================================================
-- Carga de eventos de cuadrillas (RF-34, CUC "Registrar evento" con origen
-- CUADRILLA). Requiere el listado de red ya cargado (listado_red.sql).
--
-- Uso (en el PC del laboratorio, D-25):
--   docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
--       -v ON_ERROR_STOP=1 -f /cargas/eventos_cuadrillas.sql
--
-- A diferencia del listado, aqui una fila invalida NO aborta la carga: se
-- descarta y se cuenta en carga_historica (igual que "Descartar datagrama
-- invalido"). Es idempotente: recargar no duplica eventos (evento_unico).
--
-- Decisiones sobre el formato del dataset (a confirmar en decisiones.md):
--   * fecha_hora no trae zona horaria: se toma como UTC, igual que la telemetria.
--   * tipo_evento es texto libre, no un codigo del catalogo. Se traduce por
--     palabras clave (tabla mapeo_tipo_evento de abajo); lo que no coincide con
--     ninguna se descarta. El texto original queda en evento.descripcion.
--   * meter_id puede venir sin el guion del macromedidor (MACRO-T101): se
--     normaliza a MACRO-T-101 antes de validar.
-- =============================================================================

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

-- Traduccion de tipo_evento (texto libre) a codigo del catalogo. Se evalua en
-- orden de prioridad: la primera palabra clave que coincida gana.
CREATE TEMP TABLE mapeo_tipo_evento (
    prioridad    SMALLINT PRIMARY KEY,
    patron       TEXT NOT NULL,   -- expresion regular, sin distinguir mayusculas
    event_code   TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO mapeo_tipo_evento VALUES
    -- Manipulacion o conexion ilegal: posible hurto (QAW de fraude).
    (1, 'derivaci|bypass|sello|bornera|adulter|acometida|manipul|fraude', 'TAMPER_ALARM'),
    -- Sobrecarga del transformador (el catalogo la reserva al macromedidor).
    (2, 'sobrecarga|overload',                                            'OVERLOAD'),
    -- Corte de alimentacion aguas arriba del medidor.
    (3, 'fusible|corte|sin servicio|apag',                                'LAST_GASP'),
    -- Caida de tension.
    (4, 'tensi[oó]n baja|baja tensi[oó]n|ca[ií]da de tensi[oó]n|sag',     'VOLTAGE_SAG');

CREATE TEMP TABLE cuadrilla_normalizada ON COMMIT DROP AS
SELECT s.*,
       regexp_replace(trim(s.meter_id), '^MACRO-T(\d{3})$', 'MACRO-T-\1') AS meter_id_norm,
       trim(s.transformer_id)                                               AS transformer_id_norm,
       (SELECT m.event_code FROM mapeo_tipo_evento m
         WHERE s.tipo_evento ~* m.patron ORDER BY m.prioridad LIMIT 1)      AS event_code,
       -- La fecha se interpreta en UTC (SET LOCAL timezone arriba).
       CASE WHEN s.fecha_hora ~ '^\d{4}-\d{2}-\d{2} \d{2}:\d{2}(:\d{2})?$'
            THEN s.fecha_hora::timestamptz END                               AS ts
FROM stg_cuadrilla s;

-- Una fila es valida si su medidor respeta el contrato (spec 01), su
-- transformador existe, la fecha se pudo leer y el tipo se pudo traducir a un
-- codigo activo del catalogo. Misma regla que el Validador: OVERLOAD solo
-- para macromedidores.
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

-- Lo descartado se reporta con su motivo para revisarlo a mano.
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

-- AC-03-4 aplicado a esta carga: filas_ok + filas_descartadas = filas del archivo.
INSERT INTO carga_historica (archivo, estado, filas_ok, filas_descartadas, fin)
VALUES ('eventos_cuadrillas.csv', 'COMPLETADA',
        (SELECT count(*) FROM cuadrilla_valida),
        (SELECT count(*) FROM stg_cuadrilla) - (SELECT count(*) FROM cuadrilla_valida),
        now());

COMMIT;
