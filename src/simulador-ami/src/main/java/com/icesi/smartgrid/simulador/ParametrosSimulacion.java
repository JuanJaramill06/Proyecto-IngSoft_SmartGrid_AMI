package com.icesi.smartgrid.simulador;

import java.util.HashMap;
import java.util.Map;

/**
 * Parametros de una corrida del simulador (docs/specs/05-simulador.md). Se leen de los
 * argumentos de linea de comandos con el formato {@code --nombre valor} (RF-19c).
 */
public record ParametrosSimulacion(
        Modo modo,
        double tasaMsgPorSegundo,
        int duracionSegundos,
        double pctCriticos,
        int numMedidores,
        int numMacros,
        int numTerminales,
        String destino,
        long semilla,
        String rutaDatasetCsv,
        double pctRedInestable,
        String idCorrida,
        int concurrencia
) {

    public enum Modo { CONTINUO, RAFAGA }

    /** Envios HTTP simultaneos por defecto (pool del {@link Despachador}). */
    public static final int CONCURRENCIA_POR_DEFECTO = 256;

    public ParametrosSimulacion {
        if (tasaMsgPorSegundo <= 0) {
            throw new IllegalArgumentException("--tasa debe ser mayor que 0");
        }
        if (duracionSegundos <= 0) {
            throw new IllegalArgumentException("--duracion debe ser mayor que 0");
        }
        if (pctCriticos < 0 || pctCriticos > 1) {
            throw new IllegalArgumentException("--pct-criticos debe estar en [0,1]");
        }
        if (pctRedInestable < 0 || pctRedInestable > 1) {
            throw new IllegalArgumentException("--red-inestable debe estar en [0,1]");
        }
        if (numMedidores < 0 || numMacros < 0 || numTerminales < 0) {
            throw new IllegalArgumentException("el numero de dispositivos no puede ser negativo");
        }
        if (destino == null || destino.isBlank()) {
            throw new IllegalArgumentException("--destino es obligatorio");
        }
        if (concurrencia <= 0) {
            throw new IllegalArgumentException("--concurrencia debe ser mayor que 0");
        }
    }

    /** Igual que el canonico, con la concurrencia por defecto. */
    public ParametrosSimulacion(Modo modo, double tasaMsgPorSegundo, int duracionSegundos, double pctCriticos,
                                int numMedidores, int numMacros, int numTerminales, String destino, long semilla,
                                String rutaDatasetCsv, double pctRedInestable, String idCorrida) {
        this(modo, tasaMsgPorSegundo, duracionSegundos, pctCriticos, numMedidores, numMacros, numTerminales,
                destino, semilla, rutaDatasetCsv, pctRedInestable, idCorrida, CONCURRENCIA_POR_DEFECTO);
    }

    /** RF-15: el modo rafaga fija la tasa del QAW-1 (2.500 dg/s), solo varia la duracion. */
    private static final double TASA_RAFAGA_QAW1 = 2500.0;

    public static ParametrosSimulacion deArgumentos(String[] args) {
        Map<String, String> flags = leerFlags(args);
        Modo modo = Modo.valueOf(flags.getOrDefault("modo", "CONTINUO").toUpperCase());
        double tasa = modo == Modo.RAFAGA
                ? Double.parseDouble(flags.getOrDefault("tasa", String.valueOf(TASA_RAFAGA_QAW1)))
                : Double.parseDouble(flags.getOrDefault("tasa", "24"));
        return new ParametrosSimulacion(
                modo,
                tasa,
                Integer.parseInt(flags.getOrDefault("duracion", "60")),
                Double.parseDouble(flags.getOrDefault("pct-criticos", "0")),
                Integer.parseInt(flags.getOrDefault("medidores", "10")),
                Integer.parseInt(flags.getOrDefault("macros", "1")),
                Integer.parseInt(flags.getOrDefault("terminales", "0")),
                flags.getOrDefault("destino", "http://localhost:8080"),
                Long.parseLong(flags.getOrDefault("semilla", "42")),
                flags.get("dataset"),
                Double.parseDouble(flags.getOrDefault("red-inestable", "0")),
                flags.getOrDefault("id-corrida", String.valueOf(System.currentTimeMillis())),
                Integer.parseInt(flags.getOrDefault("concurrencia", String.valueOf(CONCURRENCIA_POR_DEFECTO)))
        );
    }

    private static Map<String, String> leerFlags(String[] args) {
        Map<String, String> flags = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                continue;
            }
            String nombre = arg.substring(2);
            String valor = (i + 1 < args.length && !args[i + 1].startsWith("--")) ? args[++i] : "true";
            flags.put(nombre, valor);
        }
        return flags;
    }
}
