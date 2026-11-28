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

/**
 * Base JDBC comun a todos los repositorios de {@code persistencia}
 * (docs/specs/02-nucleo-dominio.md: "JDBC, sin ORM pesado; insercion por lotes").
 *
 * <ul>
 *   <li>Sin Spring ni ORM: solo {@code java.sql}/{@code javax.sql}, para usarse igual en el
 *       monolito y en los servicios del distribuido (D-05).</li>
 *   <li>Transacciones explicitas con {@link #enTransaccion(Supplier)}: dentro del bloque,
 *       todas las operaciones de este ejecutor (y de los repositorios que lo comparten) usan
 *       la misma conexion. Fuera de un bloque, cada operacion es su propia transaccion.
 *       Esto permite el flujo sincrono del monolito (lectura + evento + alarma en una sola
 *       transaccion, RF-10) sin acoplar los repositorios entre si.</li>
 *   <li>Lotes de a lo sumo {@value #TAMANO_LOTE} filas (RF-06).</li>
 *   <li>Marcas de tiempo siempre como {@code OffsetDateTime} en UTC: el resultado no depende
 *       de la zona horaria de la sesion, que el driver JDBC toma de la JVM (db/postgresql.conf).</li>
 * </ul>
 */
public class EjecutorSql {

    /** RF-06: tamano maximo de un lote de insercion. */
    public static final int TAMANO_LOTE = 500;

    /** Asigna los parametros de una sentencia preparada. */
    @FunctionalInterface
    public interface Parametros {
        void asignar(PreparedStatement sentencia) throws SQLException;
    }

    /** Asigna los parametros de una sentencia preparada a partir de un elemento de un lote. */
    @FunctionalInterface
    public interface ParametrosDe<T> {
        void asignar(PreparedStatement sentencia, T elemento) throws SQLException;
    }

    /** Convierte la fila actual de un {@link ResultSet} en un objeto. */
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

    // ------------------------------------------------------------------ transacciones

    /**
     * Ejecuta {@code trabajo} en una sola transaccion: confirma si termina bien y revierte
     * si lanza cualquier excepcion. Un bloque anidado se une a la transaccion exterior.
     */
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

    // ------------------------------------------------------------------ operaciones

    /** INSERT/UPDATE/DELETE; devuelve las filas afectadas. */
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

    /** Consulta que devuelve a lo sumo una fila. */
    public <T> Optional<T> consultarUno(String sql, Parametros parametros, MapeadorFila<T> mapeador) {
        List<T> filas = consultar(sql, parametros, mapeador);
        if (filas.size() > 1) {
            throw new ErrorPersistencia("se esperaba a lo sumo una fila y hubo " + filas.size() + ": " + sql, null);
        }
        return filas.stream().findFirst();
    }

    /**
     * RF-06: ejecuta {@code sql} una vez por elemento, agrupando en lotes de a lo sumo
     * {@value #TAMANO_LOTE}. Todo el conjunto va en una transaccion (la actual o una nueva):
     * o entran todos los lotes o ninguno.
     *
     * @return numero de lotes enviados a la base de datos
     */
    public <T> int lote(String sql, Collection<T> elementos, ParametrosDe<T> parametros) {
        return ejecutarLote(sql, elementos, parametros).lotes();
    }

    /**
     * Igual que {@link #lote}, pero devuelve cuantas filas cambiaron de verdad. Con
     * {@code ON CONFLICT DO NOTHING} un duplicado cuenta 0: sirve para saber cuantas
     * lecturas se persistieron (metrica "persistidos" de spec 09, RF-47).
     */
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

    /** Suma los conteos de un executeBatch; SUCCESS_NO_INFO (-2) no aporta un numero. */
    private static int sumarAfectadas(int[] conteos) {
        int total = 0;
        for (int conteo : conteos) {
            if (conteo > 0) {
                total += conteo;
            }
        }
        return total;
    }

    // ------------------------------------------------------------------ tiempos (RNF-05)

    /** Instant -> parametro TIMESTAMPTZ, independiente de la zona de la sesion. */
    public static void asignarInstante(PreparedStatement sentencia, int posicion, Instant instante)
            throws SQLException {
        if (instante == null) {
            sentencia.setNull(posicion, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            sentencia.setObject(posicion, instante.atOffset(ZoneOffset.UTC));
        }
    }

    /** Columna TIMESTAMPTZ -> Instant (o null). */
    public static Instant leerInstante(ResultSet fila, String columna) throws SQLException {
        OffsetDateTime valor = fila.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    // ------------------------------------------------------------------ interno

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
