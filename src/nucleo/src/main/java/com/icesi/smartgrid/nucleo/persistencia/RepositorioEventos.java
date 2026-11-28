package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.Evento;
import com.icesi.smartgrid.nucleo.dominio.OrigenEvento;

import java.time.Instant;
import java.util.List;

/**
 * Eventos distintos de NORMAL (tabla {@code evento}; CUC "Persistir eventos", RF-34).
 * Llegan por telemetria, terminales de campo o reportes de cuadrilla.
 */
public class RepositorioEventos {

    private static final String REGISTRAR =
            "INSERT INTO evento (meter_id, transformer_id, ts, event_code, origen, descripcion) "
            + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT ON CONSTRAINT evento_unico DO NOTHING";

    private static final String DE_UN_TRANSFORMADOR =
            "SELECT meter_id, transformer_id, ts, event_code, origen, descripcion FROM evento "
            + "WHERE transformer_id = ? AND ts >= ? AND ts < ? ORDER BY ts, id";

    private final EjecutorSql sql;

    public RepositorioEventos(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    /**
     * Guarda el evento. Un reintento del mismo evento (mismo medidor, instante, codigo y
     * origen) no se duplica.
     *
     * @return {@code true} si era nuevo
     */
    public boolean registrar(Evento evento) {
        return sql.actualizar(REGISTRAR, s -> {
            s.setString(1, evento.meterId());
            s.setString(2, evento.transformerId());
            EjecutorSql.asignarInstante(s, 3, evento.timestamp());
            s.setString(4, evento.eventCode());
            s.setString(5, evento.origen().name());
            s.setString(6, evento.descripcion());
        }) == 1;
    }

    /** Eventos de un transformador en [desde, hasta), en orden de llegada. */
    public List<Evento> deTransformador(String transformerId, Instant desde, Instant hasta) {
        return sql.consultar(DE_UN_TRANSFORMADOR, s -> {
            s.setString(1, transformerId);
            EjecutorSql.asignarInstante(s, 2, desde);
            EjecutorSql.asignarInstante(s, 3, hasta);
        }, fila -> new Evento(
                fila.getString("meter_id"),
                fila.getString("transformer_id"),
                EjecutorSql.leerInstante(fila, "ts"),
                fila.getString("event_code"),
                OrigenEvento.valueOf(fila.getString("origen")),
                fila.getString("descripcion")));
    }
}
