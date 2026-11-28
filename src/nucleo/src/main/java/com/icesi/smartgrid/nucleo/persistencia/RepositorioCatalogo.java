package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Catalogo de eventos administrable (tabla {@code catalogo_evento}; CUC "Administrar lista
 * de eventos" y "Consultar lista de eventos", RF-01c, RF-33).
 *
 * <p>{@link #cargar()} entrega el {@link CatalogoEventos} del dominio que usa el Validador.
 * Para que un cambio se aplique sin reiniciar (RF-33), quien administra llama a
 * {@link #guardar} y luego vuelve a {@link #cargar()} y reemplaza el catalogo en memoria.</p>
 */
public class RepositorioCatalogo {

    /** Una fila del catalogo, como la ve el administrador (GET/POST/PUT /api/catalogo-eventos). */
    public record EntradaCatalogo(String codigo, String descripcion, boolean esCritico, boolean activo) {
    }

    private static final String LISTAR =
            "SELECT codigo, descripcion, es_critico, activo FROM catalogo_evento ORDER BY codigo";

    private static final String GUARDAR =
            "INSERT INTO catalogo_evento (codigo, descripcion, es_critico, activo) VALUES (?, ?, ?, ?) "
            + "ON CONFLICT (codigo) DO UPDATE SET descripcion = EXCLUDED.descripcion, "
            + "es_critico = EXCLUDED.es_critico, activo = EXCLUDED.activo";

    private final EjecutorSql sql;

    public RepositorioCatalogo(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    /** Catalogo vigente: codigos activos y, entre ellos, los criticos. */
    public CatalogoEventos cargar() {
        Set<String> activos = new LinkedHashSet<>();
        Set<String> criticos = new LinkedHashSet<>();
        for (EntradaCatalogo entrada : listar()) {
            if (entrada.activo()) {
                activos.add(entrada.codigo());
                if (entrada.esCritico()) {
                    criticos.add(entrada.codigo());
                }
            }
        }
        return CatalogoEventos.de(activos, criticos);
    }

    /** Todas las entradas, incluidas las inactivas. */
    public List<EntradaCatalogo> listar() {
        return sql.consultar(LISTAR, fila -> new EntradaCatalogo(
                fila.getString("codigo"),
                fila.getString("descripcion"),
                fila.getBoolean("es_critico"),
                fila.getBoolean("activo")));
    }

    public Optional<EntradaCatalogo> buscar(String codigo) {
        return listar().stream().filter(e -> e.codigo().equals(codigo)).findFirst();
    }

    /**
     * Crea o modifica una entrada. Las reglas las aplica la base de datos (db/init.sql):
     * codigo en mayusculas, un critico debe estar activo y NORMAL no se puede tocar; si se
     * violan, lanza {@link ErrorPersistencia}.
     */
    public void guardar(EntradaCatalogo entrada) {
        sql.actualizar(GUARDAR, s -> {
            s.setString(1, entrada.codigo());
            s.setString(2, entrada.descripcion());
            s.setBoolean(3, entrada.esCritico());
            s.setBoolean(4, entrada.activo());
        });
    }
}
