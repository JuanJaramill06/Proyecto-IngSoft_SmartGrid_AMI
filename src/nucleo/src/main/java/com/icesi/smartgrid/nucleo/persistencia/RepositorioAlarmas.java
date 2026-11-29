package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.Alarma;
import com.icesi.smartgrid.nucleo.dominio.EstadoAlarma;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Alarmas criticas (tabla {@code alarma}; CUC "Registrar alarma", "Persistir alarma",
 * "Consultar alarmas" y "Atender alarma", RF-11).
 */
public class RepositorioAlarmas {

    /**
     * Alarma tal como quedo guardada: el {@link Alarma} del dominio mas lo que pone la base
     * de datos (id para {@code PATCH /api/alarmas/{id}}, hora de registro y de atencion).
     * {@code creadaEn - alarma.timestamp()} es la latencia de la alarma (spec 09).
     */
    public record AlarmaRegistrada(long id, Alarma alarma, String circuitoId, Instant creadaEn, Instant atendidaEn,
                                   Instant normalizadaEn) {
        /** Sin normalizar (NUEVA o ATENDIDA). */
        public AlarmaRegistrada(long id, Alarma alarma, String circuitoId, Instant creadaEn, Instant atendidaEn) {
            this(id, alarma, circuitoId, creadaEn, atendidaEn, null);
        }
    }

    private static final String COLUMNAS =
            "a.id, a.meter_id, a.transformer_id, a.ts, a.event_code, a.estado, a.atendida_por, "
            + "a.creada_en, a.atendida_en, a.normalizada_en, t.circuito_id";

    private static final String REGISTRAR =
            "WITH nueva AS (INSERT INTO alarma (meter_id, transformer_id, ts, event_code) VALUES (?, ?, ?, ?) "
            + "ON CONFLICT ON CONSTRAINT alarma_unica DO NOTHING RETURNING *) "
            + "SELECT " + COLUMNAS + " FROM nueva a JOIN transformador t ON t.id = a.transformer_id";

    private static final String POR_ID =
            "SELECT " + COLUMNAS + " FROM alarma a JOIN transformador t ON t.id = a.transformer_id WHERE a.id = ?";

    private static final String POR_ESTADO =
            "SELECT " + COLUMNAS + " FROM alarma a JOIN transformador t ON t.id = a.transformer_id "
            + "WHERE a.estado = ? ORDER BY a.creada_en DESC, a.id DESC LIMIT ?";

    private static final String POR_ESTADO_EN_CIRCUITOS =
            "SELECT " + COLUMNAS + " FROM alarma a JOIN transformador t ON t.id = a.transformer_id "
            + "WHERE a.estado = ? AND t.circuito_id = ANY (?) ORDER BY a.creada_en DESC, a.id DESC LIMIT ?";

    private static final String TRANSFORMADORES_CON_ALARMA_ACTIVA =
            "SELECT DISTINCT transformer_id FROM alarma WHERE estado <> 'NORMALIZADA'";

    private static final String ATENDER =
            "WITH atendida AS (UPDATE alarma SET estado = 'ATENDIDA', atendida_por = ?, atendida_en = now() "
            + "WHERE id = ? AND estado = 'NUEVA' RETURNING *) "
            + "SELECT " + COLUMNAS + " FROM atendida a JOIN transformador t ON t.id = a.transformer_id";

    // Solo quien la atiende la cierra (CUC S-05: "registrar quien la atiende y como avanza").
    private static final String NORMALIZAR =
            "WITH normalizada AS (UPDATE alarma SET estado = 'NORMALIZADA', normalizada_en = now() "
            + "WHERE id = ? AND estado = 'ATENDIDA' AND atendida_por = ? RETURNING *) "
            + "SELECT " + COLUMNAS + " FROM normalizada a JOIN transformador t ON t.id = a.transformer_id";

    private final EjecutorSql sql;

    public RepositorioAlarmas(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    /**
     * Registra una alarma NUEVA. Si el mismo critico ya genero alarma (mismo medidor,
     * instante y codigo) no se duplica (AC-13-6) y se devuelve vacio: quien llama sabe que
     * no debe notificarla otra vez.
     */
    public Optional<AlarmaRegistrada> registrar(Alarma alarma) {
        if (alarma.estado() != EstadoAlarma.NUEVA) {
            throw new IllegalArgumentException("solo se registran alarmas NUEVA: " + alarma);
        }
        return sql.consultarUno(REGISTRAR, s -> {
            s.setString(1, alarma.meterId());
            s.setString(2, alarma.transformerId());
            EjecutorSql.asignarInstante(s, 3, alarma.timestamp());
            s.setString(4, alarma.eventCode());
        }, RepositorioAlarmas::mapear);
    }

    public Optional<AlarmaRegistrada> porId(long id) {
        return sql.consultarUno(POR_ID, s -> s.setLong(1, id), RepositorioAlarmas::mapear);
    }

    /** {@code GET /api/alarmas?estado=}: las mas recientes primero. */
    public List<AlarmaRegistrada> porEstado(EstadoAlarma estado, int limite) {
        validarLimite(limite);
        return sql.consultar(POR_ESTADO, s -> {
            s.setString(1, estado.name());
            s.setInt(2, limite);
        }, RepositorioAlarmas::mapear);
    }

    /** Alarmas de los circuitos asignados a un operador (RF-28b, RF-35b). */
    public List<AlarmaRegistrada> porEstadoEnCircuitos(EstadoAlarma estado, Collection<String> circuitos, int limite) {
        validarLimite(limite);
        if (circuitos.isEmpty()) {
            return List.of();
        }
        return sql.consultar(POR_ESTADO_EN_CIRCUITOS, s -> {
            s.setString(1, estado.name());
            Array arreglo = s.getConnection().createArrayOf("text", circuitos.toArray());
            s.setArray(2, arreglo);
            s.setInt(3, limite);
        }, RepositorioAlarmas::mapear);
    }

    /** Mapa y panel (RF-32/RF-35b): transformadores con alguna alarma sin normalizar (NUEVA o ATENDIDA). */
    public Set<String> transformadoresConAlarmaActiva() {
        return new HashSet<>(sql.consultar(TRANSFORMADORES_CON_ALARMA_ACTIVA, fila -> fila.getString(1)));
    }

    /**
     * CUC "Atender alarma": pasa de NUEVA a ATENDIDA. Es atomico: si dos operadores la
     * atienden a la vez, solo uno gana.
     *
     * @return la alarma atendida, o vacio si no existe o ya estaba atendida
     */
    public Optional<AlarmaRegistrada> atender(long id, String usuario) {
        if (usuario == null || usuario.isBlank()) {
            throw new IllegalArgumentException("usuario es obligatorio para atender la alarma");
        }
        return sql.consultarUno(ATENDER, s -> {
            s.setString(1, usuario);
            s.setLong(2, id);
        }, RepositorioAlarmas::mapear);
    }

    /**
     * CUC S-05 paso 6 "Marcar como normalizada": ATENDIDA -> NORMALIZADA, solo por el operador
     * que la atiende. Atomico, igual que {@link #atender}.
     *
     * @return la alarma normalizada, o vacio si no existe, no esta ATENDIDA o la atiende otro
     */
    public Optional<AlarmaRegistrada> normalizar(long id, String usuario) {
        if (usuario == null || usuario.isBlank()) {
            throw new IllegalArgumentException("usuario es obligatorio para normalizar la alarma");
        }
        return sql.consultarUno(NORMALIZAR, s -> {
            s.setLong(1, id);
            s.setString(2, usuario);
        }, RepositorioAlarmas::mapear);
    }

    private static void validarLimite(int limite) {
        if (limite <= 0) {
            throw new IllegalArgumentException("limite debe ser positivo: " + limite);
        }
    }

    private static AlarmaRegistrada mapear(ResultSet fila) throws SQLException {
        Alarma alarma = new Alarma(
                fila.getString("meter_id"),
                fila.getString("transformer_id"),
                EjecutorSql.leerInstante(fila, "ts"),
                fila.getString("event_code"),
                EstadoAlarma.valueOf(fila.getString("estado")),
                fila.getString("atendida_por"));
        return new AlarmaRegistrada(
                fila.getLong("id"),
                alarma,
                fila.getString("circuito_id"),
                EjecutorSql.leerInstante(fila, "creada_en"),
                EjecutorSql.leerInstante(fila, "atendida_en"),
                EjecutorSql.leerInstante(fila, "normalizada_en"));
    }
}
