package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resultados del balance de energia (spec 06; CUC "Persistir resultados de balance y
 * perdidas" y "Consultar resultados"; RF-20, RF-24).
 *
 * <p>Volver a ejecutar el analisis reemplaza los resultados anteriores (upsert por
 * transformador/circuito y mes), asi el monolito y el distribuido pueden correr uno despues
 * del otro sobre la misma base y compararse (AC-06-2).</p>
 */
public class RepositorioBalance {

    /** Fuga o hurto continuo (D-13): una racha de >= 3 meses en ALTO_RIESGO. */
    public record Hallazgo(TipoHallazgo tipo, String entidadId, int mesInicio, int mesFin, Double perdidaPctMedia) {

        public int meses() {
            return mesFin - mesInicio + 1;
        }
    }

    public enum TipoHallazgo { TRANSFORMADOR, CIRCUITO }

    /** Una medicion mensual, ya ordenada por mes, para {@link #detectarRachas}. */
    public record Medicion(int mes, ClaseRiesgo clase, double perdidaPct) {
    }

    /**
     * D-13: racha de >= 3 meses CONSECUTIVOS en ALTO_RIESGO (un hueco o un mes NORMAL la
     * corta). Unica implementacion de la regla (D-05, "misma logica en las dos arquitecturas"):
     * antes estaba triplicada (aqui simplificada en {@code CalculadorBalance.esCriticoContinuo},
     * en {@code MaestroAnalitica} y en el {@code ServicioBalance} del monolito, cada una por su
     * lado); el monolito y el distribuido llaman a esta misma.
     */
    public static List<Hallazgo> detectarRachas(TipoHallazgo tipo, String entidadId, List<Medicion> ordenadas) {
        List<Hallazgo> hallazgos = new java.util.ArrayList<>();
        Integer inicio = null;
        Integer mesAnterior = null;
        List<Double> perdidasEnCurso = new java.util.ArrayList<>();

        for (Medicion medicion : ordenadas) {
            boolean continuaLaRachaAbierta = inicio != null && mesAnterior != null
                    && medicion.mes() == mesAnterior + 1 && medicion.clase() == ClaseRiesgo.ALTO_RIESGO;
            if (continuaLaRachaAbierta) {
                perdidasEnCurso.add(medicion.perdidaPct());
            } else {
                cerrarRachaSiCalifica(hallazgos, tipo, entidadId, inicio, mesAnterior, perdidasEnCurso);
                if (medicion.clase() == ClaseRiesgo.ALTO_RIESGO) {
                    inicio = medicion.mes();
                    perdidasEnCurso = new java.util.ArrayList<>(List.of(medicion.perdidaPct()));
                } else {
                    inicio = null;
                    perdidasEnCurso = new java.util.ArrayList<>();
                }
            }
            mesAnterior = medicion.mes();
        }
        cerrarRachaSiCalifica(hallazgos, tipo, entidadId, inicio, mesAnterior, perdidasEnCurso);
        return hallazgos;
    }

    private static void cerrarRachaSiCalifica(List<Hallazgo> hallazgos, TipoHallazgo tipo, String entidadId,
                                               Integer inicio, Integer fin, List<Double> perdidas) {
        if (inicio != null && perdidas.size() >= 3) {
            double media = perdidas.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            hallazgos.add(new Hallazgo(tipo, entidadId, inicio, fin, media));
        }
    }

    private static final String GUARDAR_TRANSFORMADOR =
            "INSERT INTO balance_mensual (transformer_id, mes, energia_macro, energia_medidores, perdida_kwh, "
            + "perdida_pct, clase) VALUES (?, ?, ?, ?, ?, ?, ?) "
            + "ON CONFLICT (transformer_id, mes) DO UPDATE SET energia_macro = EXCLUDED.energia_macro, "
            + "energia_medidores = EXCLUDED.energia_medidores, perdida_kwh = EXCLUDED.perdida_kwh, "
            + "perdida_pct = EXCLUDED.perdida_pct, clase = EXCLUDED.clase, calculado_en = now()";

    private static final String GUARDAR_CIRCUITO =
            "INSERT INTO balance_circuito_mensual (circuito_id, mes, energia_macro, energia_medidores, perdida_kwh, "
            + "perdida_pct, clase) VALUES (?, ?, ?, ?, ?, ?, ?) "
            + "ON CONFLICT (circuito_id, mes) DO UPDATE SET energia_macro = EXCLUDED.energia_macro, "
            + "energia_medidores = EXCLUDED.energia_medidores, perdida_kwh = EXCLUDED.perdida_kwh, "
            + "perdida_pct = EXCLUDED.perdida_pct, clase = EXCLUDED.clase, calculado_en = now()";

    private final EjecutorSql sql;

    public RepositorioBalance(EjecutorSql sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql es obligatorio");
        }
        this.sql = sql;
    }

    // ------------------------------------------------------------------ escritura

    public void guardarTransformadores(Collection<ResultadoBalance> resultados) {
        sql.lote(GUARDAR_TRANSFORMADOR, resultados, (s, r) -> {
            s.setString(1, r.transformerId());
            s.setInt(2, r.mes());
            s.setDouble(3, r.energiaMacroKwh());
            s.setDouble(4, r.energiaMedidoresKwh());
            s.setDouble(5, r.perdidaKwh());
            s.setDouble(6, r.perdidaPct());
            s.setString(7, r.clase().name());
        });
    }

    public void guardarCircuitos(Collection<ResultadoBalanceCircuito> resultados) {
        sql.lote(GUARDAR_CIRCUITO, resultados, (s, r) -> {
            s.setString(1, r.circuitoId());
            s.setInt(2, r.mes());
            s.setDouble(3, r.energiaMacroKwh());
            s.setDouble(4, r.energiaMedidoresKwh());
            s.setDouble(5, r.perdidaKwh());
            s.setDouble(6, r.perdidaPct());
            s.setString(7, r.clase().name());
        });
    }

    /** Reemplaza todos los hallazgos por los de la ultima ejecucion, en una transaccion. */
    public void reemplazarHallazgos(Collection<Hallazgo> hallazgos) {
        sql.enTransaccion(() -> {
            sql.actualizar("DELETE FROM hallazgo_critico");
            sql.lote("INSERT INTO hallazgo_critico (entidad_tipo, entidad_id, mes_inicio, mes_fin, perdida_pct_media) "
                    + "VALUES (?, ?, ?, ?, ?)", hallazgos, (s, h) -> {
                        s.setString(1, h.tipo().name());
                        s.setString(2, h.entidadId());
                        s.setInt(3, h.mesInicio());
                        s.setInt(4, h.mesFin());
                        if (h.perdidaPctMedia() == null) {
                            s.setNull(5, java.sql.Types.DOUBLE);
                        } else {
                            s.setDouble(5, h.perdidaPctMedia());
                        }
                    });
        });
    }

    // ------------------------------------------------------------------ consulta (GET /api/balance/resultados)

    /** Resultados por transformador y mes; con {@code clase} no nula, solo esa clase. */
    public List<ResultadoBalance> transformadores(ClaseRiesgo clase) {
        return sql.consultar("SELECT transformer_id, mes, energia_macro, energia_medidores, perdida_kwh, perdida_pct, clase "
                + "FROM balance_mensual WHERE (?::text IS NULL OR clase = ?) ORDER BY transformer_id, mes", s -> {
                    String valor = clase == null ? null : clase.name();
                    s.setString(1, valor);
                    s.setString(2, valor);
                }, fila -> new ResultadoBalance(
                        fila.getString("transformer_id"),
                        fila.getInt("mes"),
                        fila.getDouble("energia_macro"),
                        fila.getDouble("energia_medidores"),
                        fila.getDouble("perdida_kwh"),
                        fila.getDouble("perdida_pct"),
                        ClaseRiesgo.valueOf(fila.getString("clase"))));
    }

    /** Mapa (RF-32): la clase vigente de cada transformador es la de su mes mas reciente calculado. */
    public Map<String, ClaseRiesgo> clasesVigentes() {
        List<String[]> filas = sql.consultar(
                "SELECT DISTINCT ON (transformer_id) transformer_id, clase FROM balance_mensual "
                + "ORDER BY transformer_id, mes DESC",
                fila -> new String[] {fila.getString(1), fila.getString(2)});
        Map<String, ClaseRiesgo> resultado = new LinkedHashMap<>();
        for (String[] fila : filas) {
            resultado.put(fila[0], ClaseRiesgo.valueOf(fila[1]));
        }
        return resultado;
    }

    public List<ResultadoBalanceCircuito> circuitos() {
        return sql.consultar("SELECT circuito_id, mes, energia_macro, energia_medidores, perdida_kwh, perdida_pct, clase "
                + "FROM balance_circuito_mensual ORDER BY circuito_id, mes",
                fila -> new ResultadoBalanceCircuito(
                        fila.getString("circuito_id"),
                        fila.getInt("mes"),
                        fila.getDouble("energia_macro"),
                        fila.getDouble("energia_medidores"),
                        fila.getDouble("perdida_kwh"),
                        fila.getDouble("perdida_pct"),
                        ClaseRiesgo.valueOf(fila.getString("clase"))));
    }

    public List<Hallazgo> hallazgos() {
        return sql.consultar("SELECT entidad_tipo, entidad_id, mes_inicio, mes_fin, perdida_pct_media "
                + "FROM hallazgo_critico ORDER BY entidad_tipo, entidad_id, mes_inicio",
                fila -> new Hallazgo(
                        TipoHallazgo.valueOf(fila.getString("entidad_tipo")),
                        fila.getString("entidad_id"),
                        fila.getInt("mes_inicio"),
                        fila.getInt("mes_fin"),
                        (Double) fila.getObject("perdida_pct_media")));
    }
}
