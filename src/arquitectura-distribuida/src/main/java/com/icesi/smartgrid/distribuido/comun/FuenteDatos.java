package com.icesi.smartgrid.distribuido.comun;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Map;
import java.util.logging.Logger;

/**
 * DataSource minimo sobre el driver JDBC de PostgreSQL para los servicios del distribuido (que
 * no usan Spring). Configuracion por variables de entorno, iguales a las del monolito
 * (RNF-02, spec 10): {@code SMARTGRID_DB_HOST/PORT/NAME/USER/PASSWORD}.
 */
public final class FuenteDatos implements DataSource {

    private final String url;
    private final String usuario;
    private final String clave;

    public FuenteDatos(String url, String usuario, String clave) {
        this.url = url;
        this.usuario = usuario;
        this.clave = clave;
    }

    public static FuenteDatos delEntorno(Map<String, String> entorno) {
        String clave = entorno.get("SMARTGRID_DB_PASSWORD");
        if (clave == null || clave.isBlank()) {
            // RNF-02: sin este env var, antes se intentaba conectar sin clave y el error salia
            // despues (confuso, en el primer SELECT); mejor fallar claro al arrancar.
            throw new IllegalStateException("falta SMARTGRID_DB_PASSWORD");
        }
        String url = "jdbc:postgresql://" + entorno.getOrDefault("SMARTGRID_DB_HOST", "localhost") + ":"
                + entorno.getOrDefault("SMARTGRID_DB_PORT", "5432") + "/"
                + entorno.getOrDefault("SMARTGRID_DB_NAME", "smartgrid");
        return new FuenteDatos(url, entorno.getOrDefault("SMARTGRID_DB_USER", "smartgrid"), clave);
    }

    /**
     * Con pool (HikariCP), para servicios que escriben a menudo: el receptor guarda cada critico
     * en el outbox. {@code SMARTGRID_DB_POOL} conexiones (10 por defecto).
     */
    public static DataSource conPoolDelEntorno(Map<String, String> entorno, String nombre) {
        FuenteDatos base = delEntorno(entorno);
        com.zaxxer.hikari.HikariConfig config = new com.zaxxer.hikari.HikariConfig();
        config.setPoolName(nombre);
        config.setJdbcUrl(base.url);
        config.setUsername(base.usuario);
        config.setPassword(base.clave);
        config.setMaximumPoolSize(Integer.parseInt(entorno.getOrDefault("SMARTGRID_DB_POOL", "10")));
        config.setConnectionTimeout(5000);
        config.setInitializationFailTimeout(-1);   // arranca aunque la base aun no responda
        return new com.zaxxer.hikari.HikariDataSource(config);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url, usuario, clave);
    }

    @Override
    public Connection getConnection(String otroUsuario, String otraClave) throws SQLException {
        return DriverManager.getConnection(url, otroUsuario, otraClave);
    }

    @Override
    public PrintWriter getLogWriter() {
        return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
        // sin log propio
    }

    /** Ojo: {@link DriverManager#setLoginTimeout} es global a la JVM, no de esta instancia. */
    @Override
    public void setLoginTimeout(int segundos) {
        DriverManager.setLoginTimeout(segundos);
    }

    @Override
    public int getLoginTimeout() {
        return DriverManager.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        throw new SQLException("no es un wrapper");
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
        return false;
    }
}
