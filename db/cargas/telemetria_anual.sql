-- =============================================================================
-- Carga masiva de la telemetria del año piloto (RF-09b, AC-03-4) con COPY
--
-- telemetria_ami_piloto.csv pesa ~47 GB (~750 M filas). Cargarlo por JDBC fila a
-- fila (ServicioCargaHistoricos) tarda dias en el HDD del laboratorio (D-28); COPY
-- lo hace en una sola pasada. Lo invoca scripts/cargar-historicos.sh, que arma:
--   :mes        0 = año completo, 1..12 = solo ese mes
--   :programa   comando que entrega el CSV a COPY (cat, o awk filtrando el mes)
--   :truncar    particiones de lectura que se vacian antes (idempotencia)
--
-- Las columnas del CSV ya vienen en el orden de la tabla lectura
--   meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,
--   energia_acumulada_kwh,codigo_evento
-- y el timestamp no trae zona: se interpreta en UTC (RNF-05).
--
-- Idempotente: vacia las particiones del periodo y vuelve a cargar. Solo toca las
-- particiones de 2025; lo del simulador (fecha actual) vive en la particion
-- DEFAULT y no se borra. Una sola transaccion: si algo falla, no queda a medias.
-- =============================================================================

BEGIN;

SET LOCAL timezone = 'UTC';

INSERT INTO carga_historica (archivo, mes)
VALUES ('telemetria_ami_piloto.csv', NULLIF(:mes, 0))
RETURNING id AS carga_id \gset

TRUNCATE :truncar;

COPY lectura (meter_id, transformer_id, ts, voltage_rms, active_power, cumulative_kwh, event_code)
    FROM PROGRAM :'programa'
    WITH (FORMAT csv, HEADER true, ENCODING 'UTF8');

UPDATE carga_historica
   SET estado = 'COMPLETADA', filas_ok = :ROW_COUNT, fin = clock_timestamp()
 WHERE id = :carga_id;

COMMIT;

ANALYZE lectura;
