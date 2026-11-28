package com.icesi.smartgrid.nucleo.persistencia;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EjecutorSqlTest {

    private EjecutorSql sql;

    @BeforeEach
    void baseNueva() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
    }

    private int contar(String tabla) {
        return sql.consultar("SELECT count(*) FROM " + tabla, fila -> fila.getInt(1)).get(0);
    }

    private void insertarCircuito(String id) {
        sql.actualizar("INSERT INTO circuito (id, nombre, zona) VALUES (?, ?, ?)", s -> {
            s.setString(1, id);
            s.setString(2, "Circuito " + id);
            s.setString(3, "Zona " + id);
        });
    }

    @Test
    void elEsquemaRealSeCargaConSusSemillas() {
        assertEquals(5, contar("catalogo_evento"));
        assertEquals(3, contar("rol"));
        assertEquals(0, contar("circuito"));
    }

    @Test
    void actualizarYConsultarIdaYVuelta() {
        insertarCircuito("MT-01");

        List<String> zonas = sql.consultar("SELECT zona FROM circuito WHERE id = ?",
                s -> s.setString(1, "MT-01"), fila -> fila.getString("zona"));

        assertEquals(List.of("Zona MT-01"), zonas);
    }

    @Test
    void consultarUnoDevuelveVacioUnoOFallaSiHayVarios() {
        insertarCircuito("MT-01");
        insertarCircuito("MT-02");

        assertEquals(Optional.empty(), sql.consultarUno("SELECT id FROM circuito WHERE id = ?",
                s -> s.setString(1, "MT-99"), fila -> fila.getString(1)));
        assertEquals(Optional.of("MT-01"), sql.consultarUno("SELECT id FROM circuito WHERE id = ?",
                s -> s.setString(1, "MT-01"), fila -> fila.getString(1)));
        assertThrows(ErrorPersistencia.class, () -> sql.consultarUno("SELECT id FROM circuito",
                s -> { }, fila -> fila.getString(1)));
    }

    @Test
    void loteParteEnBloquesDeQuinientosYCargaTodo() {
        List<String> ids = IntStream.rangeClosed(1, 1201).mapToObj(i -> String.format("C-%04d", i)).toList();

        int lotes = sql.lote("INSERT INTO circuito (id, nombre, zona) VALUES (?, ?, 'Z')", ids, (s, id) -> {
            s.setString(1, id);
            s.setString(2, id);
        });

        assertEquals(3, lotes, "1201 filas = 500 + 500 + 201");
        assertEquals(1201, contar("circuito"));
    }

    @Test
    void loteConOnConflictIgnoraDuplicados() {
        insertarCircuito("C-0001");
        List<String> ids = List.of("C-0001", "C-0002", "C-0002", "C-0003");

        sql.lote("INSERT INTO circuito (id, nombre, zona) VALUES (?, ?, 'Z') ON CONFLICT DO NOTHING", ids,
                (s, id) -> {
                    s.setString(1, id);
                    s.setString(2, id);
                });

        assertEquals(3, contar("circuito"));
    }

    @Test
    void unLoteQueFallaNoDejaNadaAMedias() {
        // La fila 1001 (tercer lote) viola la PK: los dos lotes anteriores tambien se revierten.
        List<String> ids = new java.util.ArrayList<>(
                IntStream.rangeClosed(1, 1100).mapToObj(i -> String.format("C-%04d", i)).toList());
        ids.set(1000, "C-0001");

        assertThrows(ErrorPersistencia.class, () -> sql.lote(
                "INSERT INTO circuito (id, nombre, zona) VALUES (?, ?, 'Z')", ids, (s, id) -> {
                    s.setString(1, id);
                    s.setString(2, id);
                }));
        assertEquals(0, contar("circuito"));
    }

    @Test
    void enTransaccionConfirmaSiTerminaBien() {
        sql.enTransaccion(() -> {
            insertarCircuito("MT-01");
            insertarCircuito("MT-02");
        });

        assertEquals(2, contar("circuito"));
    }

    @Test
    void enTransaccionRevierteTodoSiAlgoFalla() {
        assertThrows(IllegalStateException.class, () -> sql.enTransaccion(() -> {
            insertarCircuito("MT-01");
            throw new IllegalStateException("falla en medio del flujo");
        }));

        assertEquals(0, contar("circuito"));
    }

    @Test
    void unaTransaccionAnidadaSeUneALaExterior() {
        assertThrows(ErrorPersistencia.class, () -> sql.enTransaccion(() -> {
            insertarCircuito("MT-01");
            sql.enTransaccion(() -> insertarCircuito("MT-02"));
            insertarCircuito("MT-01"); // PK duplicada: revierte tambien lo de la transaccion interna
        }));

        assertEquals(0, contar("circuito"));
    }

    @Test
    void elErrorConservaElEstadoSqlYLaCausa() {
        insertarCircuito("MT-01");

        ErrorPersistencia error = assertThrows(ErrorPersistencia.class, () -> insertarCircuito("MT-01"));

        assertTrue(error.getMessage().contains("23505"), "23505 = violacion de unicidad: " + error.getMessage());
        assertTrue(error.getCause() instanceof java.sql.SQLException);
    }

    @Test
    void losInstantesNoDependenDeLaZonaHorariaDeLaJvm() {
        // El driver JDBC fija la zona de la sesion con la de la JVM (db/postgresql.conf).
        // Con la JVM en hora de Colombia, una lectura de las 23:59:30 UTC del 31 de enero
        // debe seguir cayendo en la particion de enero y volver como el mismo Instant.
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Bogota"));
        try {
            EjecutorSql enBogota = new EjecutorSql(BaseDatosPrueba.nueva());
            Instant fin = Instant.parse("2025-01-31T23:59:30Z");

            enBogota.actualizar("INSERT INTO lectura VALUES ('SM-0001', 'T-101', ?, 120, 0.8, 10, 'NORMAL')",
                    s -> EjecutorSql.asignarInstante(s, 1, fin));

            assertEquals(List.of("America/Bogota"),
                    enBogota.consultar("SHOW timezone", fila -> fila.getString(1)), "precondicion de la prueba");
            assertEquals(List.of("lectura_2025_01"),
                    enBogota.consultar("SELECT tableoid::regclass::text FROM lectura", fila -> fila.getString(1)));
            assertEquals(List.of(fin),
                    enBogota.consultar("SELECT ts FROM lectura", fila -> EjecutorSql.leerInstante(fila, "ts")));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void instanteNuloSeGuardaComoNull() {
        sql.actualizar("INSERT INTO carga_historica (archivo, estado, fin) VALUES ('x.csv', 'EN_CURSO', ?)",
                s -> EjecutorSql.asignarInstante(s, 1, null));

        assertEquals(List.of(Optional.empty()), sql.consultar("SELECT fin FROM carga_historica",
                fila -> Optional.ofNullable(EjecutorSql.leerInstante(fila, "fin"))));
    }

    @Test
    void exigeUnaFuenteDeDatos() {
        assertThrows(IllegalArgumentException.class, () -> new EjecutorSql(null));
    }
}
