package com.icesi.smartgrid.nucleo.persistencia;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Usuarios, roles, permisos y asignacion de zonas (spec 03 §9; CUC "Iniciar sesion",
 * "Administrar roles, usuarios y permisos", "Asignar circuitos y zonas"; RF-31, RF-35e,
 * RF-28b y el bloqueo de cuenta de QAW-3, spec 13 §1).
 *
 * <p>Este repositorio nunca ve una clave: recibe y devuelve solo el hash BCrypt, que calcula
 * quien llama (el servidor de aplicacion). Asi {@code nucleo} no depende de librerias de
 * seguridad.</p>
 */
public class RepositorioUsuarios {

    /** QAW-3: al quinto intento fallido consecutivo se bloquea la cuenta. */
    public static final int MAXIMO_INTENTOS = 5;

    public record Usuario(long id, String nombre, String hashClave, String rol, boolean activo,
                          int intentosFallidos, Instant bloqueadoEn) {

        public boolean bloqueado() {
            return bloqueadoEn != null;
        }

        /** Puede iniciar sesion si esta activo y no bloqueado (la clave la verifica quien llama). */
        public boolean puedeIngresar() {
            return activo && !bloqueado();
        }
    }

    /** Resultado de un intento fallido: cuantos lleva y si con este quedo bloqueada. */
    public record IntentoFallido(int intentos, boolean bloqueada) {
    }

    /** Circuito asignado a un operador, con su zona. */
    public record Asignacion(long usuarioId, String circuitoId, String zona) {
    }

    private static final String COLUMNAS =
            "id, nombre, hash_clave, rol, activo, intentos_fallidos, bloqueado_en";

    private final EjecutorSql sql;

    public RepositorioUsuarios(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    // ------------------------------------------------------------------ usuarios

    /** @return el id del usuario creado */
    public long crear(String nombre, String hashClave, String rol) {
        return sql.consultarUno("INSERT INTO usuario (nombre, hash_clave, rol) VALUES (?, ?, ?) RETURNING id", s -> {
            s.setString(1, nombre);
            s.setString(2, hashClave);
            s.setString(3, rol);
        }, fila -> fila.getLong(1)).orElseThrow();
    }

    public Optional<Usuario> porNombre(String nombre) {
        return sql.consultarUno("SELECT " + COLUMNAS + " FROM usuario WHERE nombre = ?",
                s -> s.setString(1, nombre), RepositorioUsuarios::mapear);
    }

    public Optional<Usuario> porId(long id) {
        return sql.consultarUno("SELECT " + COLUMNAS + " FROM usuario WHERE id = ?",
                s -> s.setLong(1, id), RepositorioUsuarios::mapear);
    }

    public List<Usuario> listar() {
        return sql.consultar("SELECT " + COLUMNAS + " FROM usuario ORDER BY nombre", RepositorioUsuarios::mapear);
    }

    /** Cambia rol y estado activo. @return {@code false} si el usuario no existe */
    public boolean actualizar(long id, String rol, boolean activo) {
        return sql.actualizar("UPDATE usuario SET rol = ?, activo = ? WHERE id = ?", s -> {
            s.setString(1, rol);
            s.setBoolean(2, activo);
            s.setLong(3, id);
        }) == 1;
    }

    public boolean cambiarClave(long id, String hashClave) {
        return sql.actualizar("UPDATE usuario SET hash_clave = ? WHERE id = ?", s -> {
            s.setString(1, hashClave);
            s.setLong(2, id);
        }) == 1;
    }

    // ------------------------------------------------------------------ inicio de sesion (QAW-3)

    /**
     * Suma un intento fallido de forma atomica (dos intentos simultaneos no se pierden) y
     * bloquea la cuenta al llegar a {@value #MAXIMO_INTENTOS}. Para un nombre inexistente
     * devuelve vacio, sin revelar si el usuario existe a quien llama desde fuera.
     */
    public Optional<IntentoFallido> registrarIntentoFallido(String nombre) {
        return sql.consultarUno(
                "UPDATE usuario SET intentos_fallidos = LEAST(intentos_fallidos + 1, " + MAXIMO_INTENTOS + "), "
                + "bloqueado_en = CASE WHEN intentos_fallidos + 1 >= " + MAXIMO_INTENTOS
                + " THEN coalesce(bloqueado_en, now()) ELSE bloqueado_en END "
                + "WHERE nombre = ? RETURNING intentos_fallidos, bloqueado_en",
                s -> s.setString(1, nombre),
                fila -> new IntentoFallido(fila.getInt(1), fila.getObject(2) != null));
    }

    /** Ingreso correcto: vuelve a cero el contador (no desbloquea una cuenta bloqueada). */
    public void registrarIngresoExitoso(long id) {
        sql.actualizar("UPDATE usuario SET intentos_fallidos = 0 WHERE id = ? AND bloqueado_en IS NULL",
                s -> s.setLong(1, id));
    }

    /** Solo el ADMIN desbloquea una cuenta. */
    public boolean desbloquear(long id) {
        return sql.actualizar("UPDATE usuario SET intentos_fallidos = 0, bloqueado_en = NULL WHERE id = ?",
                s -> s.setLong(1, id)) == 1;
    }

    // ------------------------------------------------------------------ roles y permisos (RF-35e)

    /** Lo que consulta el Proxy de proteccion en cada endpoint. */
    public boolean tienePermiso(String nombreUsuario, String permiso) {
        return sql.consultarUno(
                "SELECT EXISTS (SELECT 1 FROM usuario u JOIN rol_permiso rp ON rp.rol = u.rol "
                + "WHERE u.nombre = ? AND u.activo AND u.bloqueado_en IS NULL AND rp.permiso = ?)",
                s -> {
                    s.setString(1, nombreUsuario);
                    s.setString(2, permiso);
                }, fila -> fila.getBoolean(1)).orElse(false);
    }

    public Set<String> permisosDeRol(String rol) {
        return new TreeSet<>(sql.consultar("SELECT permiso FROM rol_permiso WHERE rol = ?",
                s -> s.setString(1, rol), fila -> fila.getString(1)));
    }

    public List<String> roles() {
        return sql.consultar("SELECT codigo FROM rol ORDER BY codigo", fila -> fila.getString(1));
    }

    public void crearRol(String codigo, String descripcion) {
        sql.actualizar("INSERT INTO rol (codigo, descripcion) VALUES (?, ?)", s -> {
            s.setString(1, codigo);
            s.setString(2, descripcion);
        });
    }

    public void otorgarPermiso(String rol, String permiso) {
        sql.actualizar("INSERT INTO rol_permiso (rol, permiso) VALUES (?, ?) ON CONFLICT DO NOTHING", s -> {
            s.setString(1, rol);
            s.setString(2, permiso);
        });
    }

    public void quitarPermiso(String rol, String permiso) {
        sql.actualizar("DELETE FROM rol_permiso WHERE rol = ? AND permiso = ?", s -> {
            s.setString(1, rol);
            s.setString(2, permiso);
        });
    }

    // ------------------------------------------------------------------ asignacion de zonas

    /** Asigna un circuito a un usuario; la zona se toma del circuito. Idempotente. */
    public void asignarCircuito(long usuarioId, String circuitoId) {
        int filas = sql.actualizar(
                "INSERT INTO asignacion_zona (usuario_id, circuito_id, zona) "
                + "SELECT ?, c.id, c.zona FROM circuito c WHERE c.id = ? "
                + "ON CONFLICT (usuario_id, circuito_id) DO UPDATE SET zona = EXCLUDED.zona", s -> {
                    s.setLong(1, usuarioId);
                    s.setString(2, circuitoId);
                });
        if (filas == 0) {
            throw new IllegalArgumentException("el circuito no existe: " + circuitoId);
        }
    }

    public void quitarCircuito(long usuarioId, String circuitoId) {
        sql.actualizar("DELETE FROM asignacion_zona WHERE usuario_id = ? AND circuito_id = ?", s -> {
            s.setLong(1, usuarioId);
            s.setString(2, circuitoId);
        });
    }

    /** GET /api/asignaciones/mia y filtro de zona del panel y del SSE. */
    public List<Asignacion> asignacionesDe(long usuarioId) {
        return sql.consultar("SELECT usuario_id, circuito_id, zona FROM asignacion_zona WHERE usuario_id = ? "
                + "ORDER BY circuito_id", s -> s.setLong(1, usuarioId),
                fila -> new Asignacion(fila.getLong(1), fila.getString(2), fila.getString(3)));
    }

    /** RF-28b: nombres de los operadores activos que deben recibir una alarma de este circuito. */
    public List<String> operadoresDeCircuito(String circuitoId) {
        return sql.consultar("SELECT u.nombre FROM asignacion_zona a JOIN usuario u ON u.id = a.usuario_id "
                + "WHERE a.circuito_id = ? AND u.activo AND u.bloqueado_en IS NULL ORDER BY u.nombre",
                s -> s.setString(1, circuitoId), fila -> fila.getString(1));
    }

    // ------------------------------------------------------------------ interno

    private static Usuario mapear(ResultSet fila) throws SQLException {
        return new Usuario(
                fila.getLong("id"),
                fila.getString("nombre"),
                fila.getString("hash_clave"),
                fila.getString("rol"),
                fila.getBoolean("activo"),
                fila.getInt("intentos_fallidos"),
                EjecutorSql.leerInstante(fila, "bloqueado_en"));
    }
}
