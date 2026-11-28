package com.icesi.smartgrid.nucleo.persistencia;

import java.sql.Array;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Estado actual de medidores, transformadores y circuitos (tabla {@code estado_red};
 * CUC "Actualizar estado", RF-35b). Alimenta el panel por zona y el mapa.
 *
 * <p>Que estado corresponde a cada evento es una regla del modelo (quien llama); este
 * repositorio solo lo guarda. Lo unico que decide es el orden: un datagrama atrasado no pisa
 * un estado mas reciente.</p>
 */
public class RepositorioEstadoRed {

    public enum TipoEntidad { MEDIDOR, TRANSFORMADOR, CIRCUITO }

    public enum Estado { NORMAL, ALERTA, CRITICO }

    public record EstadoEntidad(TipoEntidad tipo, String id, Estado estado, Instant ultimoTs) {
    }

    // El WHERE del DO UPDATE ignora un estado mas viejo que el guardado (datagramas fuera de orden).
    private static final String ACTUALIZAR =
            "INSERT INTO estado_red (entidad_tipo, entidad_id, estado, ultimo_ts) VALUES (?, ?, ?, ?) "
            + "ON CONFLICT (entidad_tipo, entidad_id) DO UPDATE "
            + "SET estado = EXCLUDED.estado, ultimo_ts = EXCLUDED.ultimo_ts "
            + "WHERE estado_red.ultimo_ts <= EXCLUDED.ultimo_ts";

    private static final String CONSULTAR =
            "SELECT entidad_tipo, entidad_id, estado, ultimo_ts FROM estado_red "
            + "WHERE entidad_tipo = ? AND entidad_id = ANY (?) ORDER BY entidad_id";

    private static final String DE_CIRCUITOS =
            "SELECT e.entidad_tipo, e.entidad_id, e.estado, e.ultimo_ts FROM estado_red e "
            + "LEFT JOIN transformador t ON e.entidad_tipo = 'TRANSFORMADOR' AND t.id = e.entidad_id "
            + "WHERE (e.entidad_tipo = 'CIRCUITO' AND e.entidad_id = ANY (?)) "
            + "   OR (e.entidad_tipo = 'TRANSFORMADOR' AND t.circuito_id = ANY (?)) "
            + "ORDER BY e.entidad_tipo, e.entidad_id";

    private final EjecutorSql sql;

    public RepositorioEstadoRed(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    /**
     * Guarda el estado si es al menos tan reciente como el que habia.
     *
     * @return {@code true} si se guardo; {@code false} si era un estado atrasado
     */
    public boolean actualizar(TipoEntidad tipo, String id, Estado estado, Instant ts) {
        return sql.actualizar(ACTUALIZAR, s -> {
            s.setString(1, tipo.name());
            s.setString(2, id);
            s.setString(3, estado.name());
            EjecutorSql.asignarInstante(s, 4, ts);
        }) == 1;
    }

    public List<EstadoEntidad> consultar(TipoEntidad tipo, Collection<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return sql.consultar(CONSULTAR, s -> {
            s.setString(1, tipo.name());
            s.setArray(2, s.getConnection().createArrayOf("text", ids.toArray()));
        }, RepositorioEstadoRed::mapear);
    }

    /** Estado de unos circuitos y de sus transformadores: el panel de un operador (RF-35b). */
    public List<EstadoEntidad> deCircuitos(Collection<String> circuitos) {
        if (circuitos.isEmpty()) {
            return List.of();
        }
        return sql.consultar(DE_CIRCUITOS, s -> {
            Array arreglo = s.getConnection().createArrayOf("text", circuitos.toArray());
            s.setArray(1, arreglo);
            s.setArray(2, arreglo);
        }, RepositorioEstadoRed::mapear);
    }

    private static EstadoEntidad mapear(java.sql.ResultSet fila) throws java.sql.SQLException {
        return new EstadoEntidad(
                TipoEntidad.valueOf(fila.getString("entidad_tipo")),
                fila.getString("entidad_id"),
                Estado.valueOf(fila.getString("estado")),
                EjecutorSql.leerInstante(fila, "ultimo_ts"));
    }
}
