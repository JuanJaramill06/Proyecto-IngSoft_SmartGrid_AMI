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
