package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.Circuito;
import com.icesi.smartgrid.nucleo.dominio.Medidor;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Transformador;

import java.util.List;

/**
 * Topologia de la red (circuito, transformador, medidor) cargada por db/cargas/listado_red.sql.
 *
 * <p>RF-01b: el Validador y "Combinar datos de red" usan la topologia EN MEMORIA, sin consultar
 * la base de datos por cada datagrama. Este repositorio la lee una vez al arrancar el servicio
 * (y de nuevo si se recarga el listado) y entrega un {@link TopologiaEnMemoria} del dominio.</p>
 */
public class RepositorioTopologia {

    private final EjecutorSql sql;

    public RepositorioTopologia(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    /** Lee las tres tablas en una sola transaccion, para que la foto sea consistente. */
    public TopologiaEnMemoria cargar() {
        return sql.enTransaccion(() -> new TopologiaEnMemoria(circuitos(), transformadores(), medidores()));
    }

    public List<Circuito> circuitos() {
        return sql.consultar("SELECT id, nombre, zona FROM circuito ORDER BY id",
                fila -> new Circuito(fila.getString("id"), fila.getString("nombre"), fila.getString("zona")));
    }

    /** Tambien sirve para GET /api/mapa/transformadores (coordenadas, RF-32). */
    public List<Transformador> transformadores() {
        return sql.consultar("SELECT id, nombre, circuito_id, lat, lon, zona FROM transformador ORDER BY id",
                fila -> new Transformador(
                        fila.getString("id"),
                        fila.getString("nombre"),
                        fila.getString("circuito_id"),
                        fila.getDouble("lat"),
                        fila.getDouble("lon"),
                        fila.getString("zona")));
    }

    public List<Medidor> medidores() {
        return sql.consultar("SELECT id, transformer_id, es_macro FROM medidor ORDER BY id",
                fila -> new Medidor(fila.getString("id"), fila.getString("transformer_id"), fila.getBoolean("es_macro")));
    }
}
