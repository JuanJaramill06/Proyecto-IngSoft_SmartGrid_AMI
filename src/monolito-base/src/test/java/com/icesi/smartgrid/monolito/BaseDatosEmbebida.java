package com.icesi.smartgrid.monolito;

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
 * compartido por las pruebas de integracion del monolito. Se conecta a Spring con
 * {@link #registrar(DynamicPropertyRegistry)}: las mismas propiedades que en produccion
 * llegan por variables de entorno.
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

    /** Ejecuta SQL directo contra la base de pruebas (preparar o inspeccionar datos). */
    public static void ejecutar(String sql) {
        try (Connection c = servidor.getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /** Primera columna de la primera fila como numero (conteos en las pruebas). */
    public static long contar(String sql) {
        try (Connection c = servidor.getPostgresDatabase().getConnection(); Statement s = c.createStatement();
             java.sql.ResultSet r = s.executeQuery(sql)) {
            r.next();
            return r.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /** Primera columna de la primera fila como texto. */
    public static String texto(String sql) {
        try (Connection c = servidor.getPostgresDatabase().getConnection(); Statement s = c.createStatement();
             java.sql.ResultSet r = s.executeQuery(sql)) {
            return r.next() ? r.getString(1) : null;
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
        ejecutar("INSERT INTO circuito VALUES ('MT-01','Circuito MT-01 Norte','Comuna 2'), "
                + "('MT-02','Circuito MT-02 Sur','Comuna 22')");
        ejecutar("INSERT INTO transformador VALUES "
                + "('T-101','Sector-MT-01-S01','MT-01',3.461236,-76.511479,'Comuna 2'), "
                + "('T-201','Sector-MT-02-S01','MT-02',3.37,-76.53,'Comuna 22')");
        ejecutar("INSERT INTO medidor VALUES ('MACRO-T-101','T-101',TRUE), ('SM-0001','T-101',FALSE), "
                + "('SM-0002','T-101',FALSE), ('MACRO-T-201','T-201',TRUE), ('SM-0009','T-201',FALSE), "
                // Medidores extra que usan las pruebas de ingesta/alarmas (RF-01: deben existir
                // y pertenecer a ESE transformador, ver Validador.medidorPerteneceATransformador).
                + "('SM-0101','T-101',FALSE), ('SM-0201','T-101',FALSE), ('SM-0202','T-201',FALSE), "
                + "('SM-0203','T-101',FALSE), ('SM-0301','T-101',FALSE), ('SM-0302','T-201',FALSE)");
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
