package com.icesi.smartgrid.servidor;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * PostgreSQL 16 embebido con el esquema real (db/init.sql) y una topologia pequena,
 * compartido por las pruebas de integracion del servidor-aplicacion. Mismo patron que
 * {@code BaseDatosEmbebida} del monolito (RF-13: las dos APIs se prueban igual).
 */
public final class BaseDatosEmbebida {

    private static EmbeddedPostgres servidor;

    private BaseDatosEmbebida() {
    }

    public static synchronized void registrar(DynamicPropertyRegistry propiedades) {
        if (servidor == null) {
            iniciar();
        }
        propiedades.add("spring.datasource.url", () -> servidor.getJdbcUrl("postgres", "postgres"));
        propiedades.add("spring.datasource.username", () -> "postgres");
        propiedades.add("spring.datasource.password", () -> "postgres");
    }

    /** Ejecuta SQL directo contra la base de pruebas (preparar datos propios de cada prueba). */
    public static void ejecutar(String sql) {
        try (Connection c = servidor.getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    private static void iniciar() {
        try {
            servidor = EmbeddedPostgres.builder()
                    .setPGStartupWait(java.time.Duration.ofSeconds(60))
                    .setServerConfig("fsync", "off")
                    .setServerConfig("synchronous_commit", "off")
                    .start();
        } catch (IOException e) {
            throw new UncheckedIOException("no arranco PostgreSQL embebido", e);
        }
        ejecutar(leerInitSql());
        ejecutar("INSERT INTO circuito VALUES ('MT-01','Circuito MT-01 Norte','Comuna 2')");
        ejecutar("INSERT INTO transformador VALUES "
                + "('T-101','Sector-MT-01-S01','MT-01',3.461236,-76.511479,'Comuna 2')");
        ejecutar("INSERT INTO medidor VALUES ('MACRO-T-101','T-101',TRUE), ('SM-0001','T-101',FALSE)");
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
}
