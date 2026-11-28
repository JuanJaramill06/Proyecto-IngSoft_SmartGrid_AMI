package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

/**
 * Serie de tiempo de lecturas (tabla {@code lectura}, particionada por mes; docs/specs/03).
 *
 * <ul>
 *   <li>Escritura: CUC "Persistir datagramas". Idempotente por {@code (meter_id, ts)} (RF-02)
 *       y por lotes de a lo sumo 500 (RF-06).</li>
 *   <li>Lectura para el balance (spec 06): en vez de traer todas las lecturas del mes a la JVM
 *       (~86 400 por medidor), PostgreSQL devuelve el minimo y el maximo de
 *       {@code cumulative_kwh} por medidor. Es exactamente lo que necesita la regla
 *       "energia = max - min" (D-07) de {@code CalculadorBalance}.</li>
 *   <li>Toda consulta filtra por el rango de {@code ts} del mes, para que PostgreSQL lea solo
 *       esa particion (AC-03-3).</li>
 * </ul>
 */
public class RepositorioLecturas {

    private static final String INSERTAR =
            "INSERT INTO lectura (meter_id, transformer_id, ts, voltage_rms, active_power, cumulative_kwh, event_code) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (meter_id, ts) DO NOTHING";

    private static final String EXTREMOS_DE_UN_TRANSFORMADOR =
            "SELECT transformer_id, meter_id, min(cumulative_kwh) AS minimo, max(cumulative_kwh) AS maximo, "
            + "count(*) AS lecturas FROM lectura "
            + "WHERE transformer_id = ? AND ts >= ? AND ts < ? "
            + "GROUP BY transformer_id, meter_id ORDER BY meter_id";

    private static final String EXTREMOS_DE_TODO_EL_MES =
            "SELECT transformer_id, meter_id, min(cumulative_kwh) AS minimo, max(cumulative_kwh) AS maximo, "
            + "count(*) AS lecturas FROM lectura "
            + "WHERE ts >= ? AND ts < ? "
            + "GROUP BY transformer_id, meter_id ORDER BY transformer_id, meter_id";

    private static final String DE_UN_TRANSFORMADOR =
            "SELECT meter_id, transformer_id, ts, voltage_rms, active_power, cumulative_kwh, event_code "
            + "FROM lectura WHERE transformer_id = ? AND ts >= ? AND ts < ? ORDER BY ts, meter_id LIMIT ?";

    /**
     * Minimo y maximo de {@code cumulative_kwh} de un medidor en un mes.
     *
     * @param esMacro si el medidor es el macromedidor del transformador (prefijo {@code MACRO-T-})
     */
    public record ExtremosMedidor(String transformerId, String meterId, boolean esMacro,
                                  double minimoKwh, double maximoKwh, long lecturas) {

        /** Energia del mes segun D-07 (max - min); la misma que da CalculadorBalance.energiaMensual. */
        public double energiaKwh() {
            return maximoKwh - minimoKwh;
        }

        /** Los dos valores que bastan para CalculadorBalance (su max - min es el mismo). */
        public List<Double> comoLecturas() {
            return List.of(minimoKwh, maximoKwh);
        }
    }

    private final EjecutorSql sql;

    public RepositorioLecturas(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    // ------------------------------------------------------------------ escritura

    /** RF-02: devuelve {@code true} si la lectura es nueva y {@code false} si ya existia. */
    public boolean insertar(Datagrama datagrama) {
        return sql.actualizar(INSERTAR, s -> asignar(s, datagrama)) == 1;
    }

    /**
     * RF-06: inserta en lotes de a lo sumo 500 dentro de una transaccion.
     *
     * @return cuantas lecturas eran nuevas (los duplicados no cuentan)
     */
    public int insertarLote(Collection<Datagrama> datagramas) {
        return sql.loteFilasAfectadas(INSERTAR, datagramas, RepositorioLecturas::asignar);
    }

    // ------------------------------------------------------------------ lectura

    /**
     * Extremos de cada medidor de un transformador en un mes: la entrada de una tarea del
     * Master-Worker por (transformador, mes) (RF-28) y del recorrido secuencial del monolito.
     */
    public List<ExtremosMedidor> extremosDelMes(String transformerId, YearMonth mes) {
        return sql.consultar(EXTREMOS_DE_UN_TRANSFORMADOR, s -> {
            s.setString(1, transformerId);
            asignarRangoDelMes(s, 2, mes);
        }, RepositorioLecturas::mapearExtremos);
    }

    /**
     * Extremos de todos los medidores de todos los transformadores en un mes, con un solo
     * recorrido de la particion: en un HDD es mucho mas barato que una consulta por
     * transformador (RNF-07, D-06).
     */
    public List<ExtremosMedidor> extremosDelMes(YearMonth mes) {
        return sql.consultar(EXTREMOS_DE_TODO_EL_MES, s -> asignarRangoDelMes(s, 1, mes),
                RepositorioLecturas::mapearExtremos);
    }

    /** GET /api/transformadores/{id}/lecturas (spec 08): lecturas de un transformador en un rango. */
    public List<Datagrama> deTransformador(String transformerId, Instant desde, Instant hasta, int limite) {
        if (limite <= 0) {
            throw new IllegalArgumentException("limite debe ser positivo: " + limite);
        }
        return sql.consultar(DE_UN_TRANSFORMADOR, s -> {
            s.setString(1, transformerId);
            EjecutorSql.asignarInstante(s, 2, desde);
            EjecutorSql.asignarInstante(s, 3, hasta);
            s.setInt(4, limite);
        }, fila -> Datagrama.deContrato(
                fila.getString("meter_id"),
                fila.getString("transformer_id"),
                EjecutorSql.leerInstante(fila, "ts"),
                fila.getDouble("voltage_rms"),
                fila.getDouble("active_power"),
                fila.getDouble("cumulative_kwh"),
                fila.getString("event_code")));
    }

    // ------------------------------------------------------------------ interno

    private static void asignar(PreparedStatement s, Datagrama d) throws SQLException {
        s.setString(1, d.meterId());
        s.setString(2, d.transformerId());
        EjecutorSql.asignarInstante(s, 3, d.timestamp());
        s.setDouble(4, d.voltageRms());
        s.setDouble(5, d.activePower());
        s.setDouble(6, d.cumulativeKwh());
        s.setString(7, d.eventCode());
    }

    /** [primer instante del mes, primer instante del mes siguiente) en UTC. */
    private static void asignarRangoDelMes(PreparedStatement s, int posicion, YearMonth mes) throws SQLException {
        EjecutorSql.asignarInstante(s, posicion, mes.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        EjecutorSql.asignarInstante(s, posicion + 1, mes.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC));
    }

    private static ExtremosMedidor mapearExtremos(ResultSet fila) throws SQLException {
        String meterId = fila.getString("meter_id");
        return new ExtremosMedidor(
                fila.getString("transformer_id"),
                meterId,
                meterId.startsWith("MACRO-T-"),
                fila.getDouble("minimo"),
                fila.getDouble("maximo"),
                fila.getLong("lecturas"));
    }
}
