package com.icesi.smartgrid.nucleo.persistencia;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * PostgreSQL 16 embebido para las pruebas de {@code persistencia}.
 *
 * <p>Se arranca una sola vez por ejecucion de pruebas (lo detiene el propio
 * EmbeddedPostgres al terminar la JVM) y se crea una base "plantilla" con el
 * esquema real ({@code db/init.sql}, el mismo que usa Docker). Cada prueba pide una base
 * nueva copiada de la plantilla ({@code CREATE DATABASE ... TEMPLATE}), asi las pruebas no
 * se contaminan entre si y no hace falta limpiar tablas.</p>
 */
final class BaseDatosPrueba {

    private static final String PLANTILLA = "plantilla_smartgrid";
    private static final AtomicInteger SECUENCIA = new AtomicInteger();
    private static EmbeddedPostgres servidor;
    private static String anterior;

    private BaseDatosPrueba() {
    }

    /** Base nueva, con el esquema y las semillas de db/init.sql y sin datos de otras pruebas. */
    static synchronized DataSource nueva() {
        try {
            if (servidor == null) {
                // Bases desechables: sin escritura segura a disco. Acelera las pruebas y el
                // apagado (si no, en Windows supera los 30 s que surefire espera al terminar).
                // Nunca usar esto fuera de las pruebas: db/postgresql.conf deja fsync en on.
                servidor = EmbeddedPostgres.builder()
                        .setServerConfig("fsync", "off")
                        .setServerConfig("synchronous_commit", "off")
                        .setServerConfig("full_page_writes", "off")
                        .start();
                crearPlantilla();
            }
            // Solo una base de prueba viva a la vez: borrar la anterior evita acumular decenas
            // de bases que el servidor tendria que borrar al apagarse (lento en Windows).
            if (anterior != null) {
                ejecutar(servidor.getPostgresDatabase(), "DROP DATABASE IF EXISTS " + anterior + " WITH (FORCE)");
            }
            String nombre = "prueba_" + SECUENCIA.incrementAndGet();
            ejecutar(servidor.getPostgresDatabase(), "CREATE DATABASE " + nombre + " TEMPLATE " + PLANTILLA);
            anterior = nombre;
            return servidor.getDatabase("postgres", nombre);
        } catch (IOException e) {
            throw new UncheckedIOException("no arranco PostgreSQL embebido", e);
        }
    }

    private static void crearPlantilla() {
        ejecutar(servidor.getPostgresDatabase(), "CREATE DATABASE " + PLANTILLA);
        ejecutar(servidor.getDatabase("postgres", PLANTILLA), leerInitSql());
    }

    /** Busca db/init.sql subiendo desde el directorio del modulo (src/nucleo -> raiz del repo). */
    private static String leerInitSql() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null) {
            Path candidato = dir.resolve("db").resolve("init.sql");
            if (Files.isRegularFile(candidato)) {
                try {
                    return Files.readString(candidato);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("no se encontro db/init.sql desde " + System.getProperty("user.dir"));
    }

    private static void ejecutar(DataSource fuente, String sql) {
        try (Connection conexion = fuente.getConnection(); Statement sentencia = conexion.createStatement()) {
            sentencia.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("fallo preparando la base de pruebas: " + e.getMessage(), e);
        }
    }
}
