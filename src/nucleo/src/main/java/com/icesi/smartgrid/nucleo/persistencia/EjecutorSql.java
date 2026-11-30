package com.icesi.smartgrid.nucleo.persistencia;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public class EjecutorSql {

    public static final int TAMANO_LOTE = 500;

    @FunctionalInterface
    public interface Parametros {
        void asignar(PreparedStatement sentencia) throws SQLException;
    }

    @FunctionalInterface
    public interface ParametrosDe<T> {
        void asignar(PreparedStatement sentencia, T elemento) throws SQLException;
    }

    @FunctionalInterface
    public interface MapeadorFila<T> {
        T mapear(ResultSet fila) throws SQLException;
    }

    private static final Parametros SIN_PARAMETROS = sentencia -> { };

    private final DataSource fuente;
    private final ThreadLocal<Connection> conexionEnTransaccion = new ThreadLocal<>();

    public EjecutorSql(DataSource fuente) {
        if (fuente == null) {
            throw new IllegalArgumentException("fuente es obligatoria");
        }
        this.fuente = fuente;
    }

    public <T> T enTransaccion(Supplier<T> trabajo) {
        if (conexionEnTransaccion.get() != null) {
            return trabajo.get();
        }
        try (Connection conexion = fuente.getConnection()) {
            conexion.setAutoCommit(false);
            conexionEnTransaccion.set(conexion);
            try {
                T resultado = trabajo.get();
                conexion.commit();
                return resultado;
            } catch (RuntimeException | Error falla) {
                conexion.rollback();
                throw falla;
            } finally {
                conexionEnTransaccion.remove();
                conexion.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new ErrorPersistencia("no se pudo completar la transaccion", e);
        }
    }

    public void enTransaccion(Runnable trabajo) {
        enTransaccion(() -> {
            trabajo.run();
            return null;
        });
    }

    public int actualizar(String sql, Parametros parametros) {
        return conConexion(sql, conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                parametros.asignar(sentencia);
                return sentencia.executeUpdate();
            }
        });
    }

    public int actualizar(String sql) {
        return actualizar(sql, SIN_PARAMETROS);
    }

    public <T> List<T> consultar(String sql, Parametros parametros, MapeadorFila<T> mapeador) {
        return conConexion(sql, conexion -> {
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                parametros.asignar(sentencia);
                try (ResultSet filas = sentencia.executeQuery()) {
                    List<T> resultado = new ArrayList<>();
                    while (filas.next()) {
                        resultado.add(mapeador.mapear(filas));
                    }
                    return resultado;
                }
            }
        });
    }

    public <T> List<T> consultar(String sql, MapeadorFila<T> mapeador) {
        return consultar(sql, SIN_PARAMETROS, mapeador);
    }

    public <T> Optional<T> consultarUno(String sql, Parametros parametros, MapeadorFila<T> mapeador) {
        List<T> filas = consultar(sql, parametros, mapeador);
        if (filas.size() > 1) {
            throw new ErrorPersistencia("se esperaba a lo sumo una fila y hubo " + filas.size() + ": " + sql, null);
        }
        return filas.stream().findFirst();
    }

    public <T> int lote(String sql, Collection<T> elementos, ParametrosDe<T> parametros) {
        return ejecutarLote(sql, elementos, parametros).lotes();
    }

    public <T> int loteFilasAfectadas(String sql, Collection<T> elementos, ParametrosDe<T> parametros) {
        return ejecutarLote(sql, elementos, parametros).filas();
    }

    private record ResultadoLote(int lotes, int filas) {
    }

    private <T> ResultadoLote ejecutarLote(String sql, Collection<T> elementos, ParametrosDe<T> parametros) {
        if (elementos.isEmpty()) {
            return new ResultadoLote(0, 0);
        }
        return enTransaccion(() -> conConexion(sql, conexion -> {
            int lotes = 0;
            int filas = 0;
            try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
                int enLote = 0;
                for (T elemento : elementos) {
                    parametros.asignar(sentencia, elemento);
                    sentencia.addBatch();
                    if (++enLote == TAMANO_LOTE) {
                        filas += sumarAfectadas(sentencia.executeBatch());
                        lotes++;
                        enLote = 0;
                    }
                }
                if (enLote > 0) {
                    filas += sumarAfectadas(sentencia.executeBatch());
                    lotes++;
                }
            }
            return new ResultadoLote(lotes, filas);
        }));
    }

    private static int sumarAfectadas(int[] conteos) {
        int total = 0;
        for (int conteo : conteos) {
            if (conteo > 0) {
                total += conteo;
            }
        }
        return total;
    }

    public static void asignarInstante(PreparedStatement sentencia, int posicion, Instant instante)
            throws SQLException {
        if (instante == null) {
            sentencia.setNull(posicion, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            sentencia.setObject(posicion, instante.atOffset(ZoneOffset.UTC));
        }
    }

    public static Instant leerInstante(ResultSet fila, String columna) throws SQLException {
        OffsetDateTime valor = fila.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    @FunctionalInterface
    private interface OperacionConConexion<T> {
        T ejecutar(Connection conexion) throws SQLException;
    }

    private <T> T conConexion(String sql, OperacionConConexion<T> operacion) {
        Connection enCurso = conexionEnTransaccion.get();
        try {
            if (enCurso != null) {
                return operacion.ejecutar(enCurso);
            }
            try (Connection conexion = fuente.getConnection()) {
                return operacion.ejecutar(conexion);
            }
        } catch (SQLException e) {
            throw new ErrorPersistencia("fallo SQL [" + e.getSQLState() + "] en: " + sql, e);
        }
    }
}
