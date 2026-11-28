package com.icesi.smartgrid.servidor.carga;

import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.servidor.red.ContextoRed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * CUC "Cargar listado red" (RF-09, AC-03-5): corre {@code db/cargas/listado_red.sql} con
 * {@code psql} (el mismo script ya probado que usa el COPY de Postgres, spec 03) y despues
 * recarga la topologia en memoria ({@link ContextoRed#recargar()}, RF-33) para que el balance
 * y los demas endpoints vean el listado nuevo sin reiniciar el servicio.
 */
@Service
public class ServicioCargaListadoRed {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioCargaListadoRed.class);

    /** Mismo resultado para los dos lados (RF-13): exito/contadores, o el error de psql. */
    public record Resultado(boolean exito, int circuitos, int transformadores, int medidores, String error) {
    }

    private final ContextoRed contexto;
    private final String host;
    private final String puerto;
    private final String base;
    private final String usuario;
    private final String clave;
    private final String directorioSql;

    public ServicioCargaListadoRed(ContextoRed contexto,
                                    @Value("${SMARTGRID_DB_HOST:localhost}") String host,
                                    @Value("${SMARTGRID_DB_PORT:5432}") String puerto,
                                    @Value("${SMARTGRID_DB_NAME:smartgrid}") String base,
                                    @Value("${SMARTGRID_DB_USER:smartgrid}") String usuario,
                                    @Value("${SMARTGRID_DB_PASSWORD:}") String clave,
                                    @Value("${smartgrid.cargas.sql-dir:db/cargas}") String directorioSql) {
        this.contexto = contexto;
        this.host = host;
        this.puerto = puerto;
        this.base = base;
        this.usuario = usuario;
        this.clave = clave;
        this.directorioSql = directorioSql;
    }

    /** Una sola carga a la vez: evita dos {@code psql} pisandose el listado. */
    public synchronized Resultado ejecutar() {
        try {
            correrPsql(directorioSql + "/listado_red.sql");
            contexto.recargar();
            TopologiaEnMemoria red = contexto.exigir();
            Resultado resultado = new Resultado(true, red.totalCircuitos(), red.totalTransformadores(),
                    red.totalMedidores(), null);
            LOG.info("listado de red recargado: {} circuitos, {} transformadores, {} medidores",
                    resultado.circuitos(), resultado.transformadores(), resultado.medidores());
            return resultado;
        } catch (RuntimeException e) {
            LOG.error("fallo la carga del listado de red", e);
            return new Resultado(false, 0, 0, 0, e.getMessage());
        }
    }

    private void correrPsql(String rutaScript) {
        List<String> comando = List.of("psql", "-h", host, "-p", puerto, "-U", usuario, "-d", base,
                "-v", "ON_ERROR_STOP=1", "-f", rutaScript);
        ProcessBuilder constructor = new ProcessBuilder(comando);
        constructor.environment().put("PGPASSWORD", clave);
        constructor.redirectErrorStream(true);
        try {
            Process proceso = constructor.start();
            String salida = new String(proceso.getInputStream().readAllBytes());
            int codigo = proceso.waitFor();
            if (codigo != 0) {
                throw new IllegalStateException("psql termino con codigo " + codigo + ": " + salida.trim());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo ejecutar psql para " + rutaScript, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("carga del listado de red interrumpida", e);
        }
    }
}
