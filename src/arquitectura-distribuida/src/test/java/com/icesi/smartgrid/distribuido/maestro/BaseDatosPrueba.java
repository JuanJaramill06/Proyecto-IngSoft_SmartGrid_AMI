package com.icesi.smartgrid.distribuido.maestro;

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
 * PostgreSQL 16 embebido para la prueba de integracion de este modulo (misma idea que
 * {@code nucleo}'s {@code BaseDatosPrueba}, duplicada aqui porque esa es package-private en
 * {@code com.icesi.smartgrid.nucleo.persistencia} y no se puede compartir entre modulos sin un
 * jar de pruebas que no hace falta todavia para una sola clase).
 */
final class BaseDatosPrueba {

    private static final String PLANTILLA = "plantilla_smartgrid_distribuido";
    private static final AtomicInteger SECUENCIA = new AtomicInteger();
    private static EmbeddedPostgres servidor;
    private static String anterior;

    private BaseDatosPrueba() {
    }

    static synchronized DataSource nueva() {
        try {
            if (servidor == null) {
                servidor = EmbeddedPostgres.builder()
                        .setServerConfig("fsync", "off")
                        .setServerConfig("synchronous_commit", "off")
                        .setServerConfig("full_page_writes", "off")
                        .start();
                crearPlantilla();
            }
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
