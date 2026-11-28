package com.icesi.smartgrid.nucleo.persistencia;

import java.sql.Types;
import java.time.Instant;
import java.util.Optional;

/**
 * Bitacora de cargas de históricos (tabla {@code carga_historica}, docs/specs/03, RF-09b):
 * cada carga (completa o de un mes) queda registrada con cuantas filas se pudieron insertar
 * y cuantas se descartaron por invalidas.
 */
public class RepositorioCargaHistorica {

    public enum Estado { EN_CURSO, COMPLETADA, FALLIDA }

    public record Carga(long id, String archivo, Integer mes, Estado estado, long filasOk,
                         long filasDescartadas, Instant inicio, Instant fin) {
    }

    private final EjecutorSql sql;

    public RepositorioCargaHistorica(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    /** Registra el inicio de una carga (EN_CURSO) y devuelve su id. */
    public long iniciar(String archivo, Integer mes) {
        return sql.consultarUno(
                "INSERT INTO carga_historica (archivo, mes) VALUES (?, ?) RETURNING id",
                s -> {
                    s.setString(1, archivo);
                    if (mes == null) {
                        s.setNull(2, Types.SMALLINT);
                    } else {
                        s.setInt(2, mes);
                    }
                },
                fila -> fila.getLong("id")).orElseThrow();
    }

    public void completar(long id, long filasOk, long filasDescartadas) {
        cerrar(id, Estado.COMPLETADA, filasOk, filasDescartadas);
    }

    public void fallar(long id, long filasOk, long filasDescartadas) {
        cerrar(id, Estado.FALLIDA, filasOk, filasDescartadas);
    }

    private void cerrar(long id, Estado estado, long filasOk, long filasDescartadas) {
        sql.actualizar(
                "UPDATE carga_historica SET estado = ?, filas_ok = ?, filas_descartadas = ?, fin = now() "
                        + "WHERE id = ?",
                s -> {
                    s.setString(1, estado.name());
                    s.setLong(2, filasOk);
                    s.setLong(3, filasDescartadas);
                    s.setLong(4, id);
                });
    }

    /** La carga mas reciente (CUC "Cargar históricos", {@code GET} de estado). */
    public Optional<Carga> ultima() {
        return sql.consultarUno(
                "SELECT id, archivo, mes, estado, filas_ok, filas_descartadas, inicio, fin "
                        + "FROM carga_historica ORDER BY id DESC LIMIT 1",
                s -> { }, RepositorioCargaHistorica::mapear);
    }

    private static Carga mapear(java.sql.ResultSet fila) throws java.sql.SQLException {
        Object mesCol = fila.getObject("mes");
        return new Carga(
                fila.getLong("id"),
                fila.getString("archivo"),
                mesCol == null ? null : ((Number) mesCol).intValue(),
                Estado.valueOf(fila.getString("estado")),
                fila.getLong("filas_ok"),
                fila.getLong("filas_descartadas"),
                EjecutorSql.leerInstante(fila, "inicio"),
                EjecutorSql.leerInstante(fila, "fin"));
    }
}
