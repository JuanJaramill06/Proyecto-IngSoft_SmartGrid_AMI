package com.icesi.smartgrid.nucleo.persistencia;

public class RepositorioLecturaDescartada {

    private static final String GUARDAR =
            "INSERT INTO lectura_descartada (meter_id, ts, motivo, payload) VALUES (?, ?, ?, jsonb_build_object("
            + "'meter_id', ?, 'transformer_id', ?, 'timestamp', ?, 'voltage_rms', ?, 'active_power', ?, "
            + "'cumulative_kwh', ?, 'event_code', ?, 'circuito_id', ?, 'zona', ?, 'origen', ?, 'descripcion', ?))";

    private final EjecutorSql sql;

    public RepositorioLecturaDescartada(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    public void guardar(String meterId, String transformerId, String timestamp, double voltageRms,
                         double activePower, double cumulativeKwh, String eventCode, String motivo,
                         String circuitoId, String zona, String origen, String descripcion) {
        sql.actualizar(GUARDAR, s -> {
            s.setString(1, meterId);
            s.setString(2, timestamp);
            s.setString(3, motivo);
            s.setString(4, meterId);
            s.setString(5, transformerId);
            s.setString(6, timestamp);
            s.setDouble(7, voltageRms);
            s.setDouble(8, activePower);
            s.setDouble(9, cumulativeKwh);
            s.setString(10, eventCode);
            s.setString(11, circuitoId);
            s.setString(12, zona);
            s.setString(13, origen);
            s.setString(14, descripcion);
        });
    }

    public long contar() {
        return sql.consultar("SELECT count(*) FROM lectura_descartada", f -> f.getLong(1)).get(0);
    }
}
