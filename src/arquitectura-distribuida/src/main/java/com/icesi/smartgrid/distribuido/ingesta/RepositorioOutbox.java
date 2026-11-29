package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Reliable Messaging (13 §6), participante {@code PersistentStore} del lado emisor: la tabla
 * {@code outbox_critico} (db/init.sql). El critico completo va en {@code payload} (JSONB, lo arma
 * PostgreSQL con {@code jsonb_build_object}) para poder reenviarlo tal cual.
 */
public class RepositorioOutbox {

    /** Un critico guardado que aun no se confirmo. */
    public record Pendiente(long id, LecturaValidada lectura, int intentos) {
    }

    private static final String GUARDAR =
            "INSERT INTO outbox_critico (meter_id, ts, event_code, payload) VALUES (?, ?, ?, jsonb_build_object("
            + "'meter_id', ?, 'transformer_id', ?, 'timestamp', ?, 'voltage_rms', ?, 'active_power', ?, "
            + "'cumulative_kwh', ?, 'event_code', ?, 'circuito_id', ?, 'zona', ?, 'origen', ?, 'descripcion', ?)) "
            + "ON CONFLICT ON CONSTRAINT outbox_unico DO NOTHING RETURNING id";

    /**
     * Reclama hasta {@code limite} pendientes en una sola sentencia atomica: {@code FOR UPDATE
     * SKIP LOCKED} hace que, si 2 receptores corren esto al mismo tiempo, cada uno se quede con
     * filas DISTINTAS (el otro las salta porque estan bloqueadas), en vez de que ambos lean las
     * mismas y las reenvien por duplicado (el inbox lo deduplicaria, pero es trabajo de mas).
     * El UPDATE que reclama ya suma el intento (antes era una sentencia aparte, sumarIntento).
     */
    private static final String RECLAMAR_PENDIENTES =
            "WITH candidatos AS ("
            + "  SELECT id FROM outbox_critico WHERE estado = 'PENDIENTE' ORDER BY creado_en, id LIMIT ? "
            + "  FOR UPDATE SKIP LOCKED"
            + ") "
            + "UPDATE outbox_critico o SET intentos = intentos + 1 FROM candidatos c WHERE o.id = c.id "
            + "RETURNING o.id, o.intentos, o.payload->>'meter_id' AS meter_id, "
            + "o.payload->>'transformer_id' AS transformer_id, o.payload->>'timestamp' AS ts, "
            + "(o.payload->>'voltage_rms')::float8 AS voltage_rms, (o.payload->>'active_power')::float8 AS active_power, "
            + "(o.payload->>'cumulative_kwh')::float8 AS cumulative_kwh, o.payload->>'event_code' AS event_code, "
            + "o.payload->>'circuito_id' AS circuito_id, o.payload->>'zona' AS zona, "
            + "o.payload->>'origen' AS origen, o.payload->>'descripcion' AS descripcion";

    private final EjecutorSql sql;

    public RepositorioOutbox(EjecutorSql sql) {
        this.sql = sql;
    }

    /**
     * Guarda el critico ANTES de enviarlo (paso 1 de 13 §6).
     *
     * @return su id si es nuevo; vacio si el dispositivo ya lo habia enviado (primer salto
     *         deduplicado por (meter_id, ts, event_code))
     */
    public Optional<Long> guardar(LecturaValidada l) {
        Datagrama d = l.datagrama;
        return sql.consultarUno(GUARDAR, s -> {
            s.setString(1, d.meterId);
            EjecutorSql.asignarInstante(s, 2, Instant.parse(d.timestamp));
            s.setString(3, d.eventCode);
            s.setString(4, d.meterId);
            s.setString(5, d.transformerId);
            s.setString(6, d.timestamp);
            s.setDouble(7, d.voltageRms);
            s.setDouble(8, d.activePower);
            s.setDouble(9, d.cumulativeKwh);
            s.setString(10, d.eventCode);
            s.setString(11, l.circuitoId);
            s.setString(12, l.zona);
            s.setString(13, l.origen);
            s.setString(14, l.descripcion);
        }, fila -> fila.getLong(1));
    }

    /** Paso 4: el destino confirmo; ya no se reenvia. */
    public void confirmar(long id) {
        sql.actualizar("UPDATE outbox_critico SET estado = 'CONFIRMADO' WHERE id = ?", s -> s.setLong(1, id));
    }

    /**
     * Paso 5: reclama (marca el intento) hasta {@code limite} pendientes, los mas viejos
     * primero; dos receptores reclamando a la vez se reparten filas distintas (ver
     * {@link #RECLAMAR_PENDIENTES}), nunca las mismas.
     */
    public List<Pendiente> reclamarPendientes(int limite) {
        return sql.consultar(RECLAMAR_PENDIENTES, s -> s.setInt(1, limite), RepositorioOutbox::mapear);
    }

    public long contarPendientes() {
        return sql.consultar("SELECT count(*) FROM outbox_critico WHERE estado = 'PENDIENTE'", f -> f.getLong(1)).get(0);
    }

    /**
     * Nadie borraba las filas CONFIRMADO: la tabla solo crecia. Purga lo confirmado hace mas de
     * {@code antesDe} (margen de auditoria antes de borrar); @return cuantas se borraron.
     */
    public int purgarConfirmados(Instant antesDe) {
        return sql.actualizar("DELETE FROM outbox_critico WHERE estado = 'CONFIRMADO' AND creado_en < ?",
                s -> EjecutorSql.asignarInstante(s, 1, antesDe));
    }

    private static Pendiente mapear(ResultSet f) throws SQLException {
        Datagrama d = new Datagrama(f.getString("meter_id"), f.getString("transformer_id"), f.getString("ts"),
                f.getDouble("voltage_rms"), f.getDouble("active_power"), f.getDouble("cumulative_kwh"),
                f.getString("event_code"));
        LecturaValidada l = new LecturaValidada(d, f.getString("circuito_id"), f.getString("zona"),
                f.getString("origen"), f.getString("descripcion"));
        return new Pendiente(f.getLong("id"), l, f.getInt("intentos"));
    }
}
