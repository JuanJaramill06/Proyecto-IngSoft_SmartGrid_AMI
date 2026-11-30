package com.icesi.smartgrid.nucleo.dominio;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ColumnasDataset {

    public static final List<String> CAMPOS =
            List.of("meter_id", "transformer_id", "timestamp", "voltage_rms", "active_power", "cumulative_kwh", "event_code");

    private static final Map<String, String> SINONIMOS = Map.of(
            "voltaje_rms", "voltage_rms",
            "potencia_activa_kw", "active_power",
            "potencia_activa", "active_power",
            "energia_acumulada_kwh", "cumulative_kwh",
            "codigo_evento", "event_code");

    private ColumnasDataset() {
    }

    public static Map<String, Integer> indexar(String encabezado) {
        if (encabezado == null || encabezado.isBlank()) {
            throw new IllegalArgumentException("el CSV no tiene encabezado");
        }
        String[] nombres = encabezado.replace(String.valueOf((char) 0xFEFF), "").split(",");
        Map<String, Integer> indices = new HashMap<>();
        for (int i = 0; i < nombres.length; i++) {
            String nombre = nombres[i].trim().toLowerCase();
            indices.putIfAbsent(SINONIMOS.getOrDefault(nombre, nombre), i);
        }
        for (String campo : CAMPOS) {
            if (!indices.containsKey(campo)) {
                throw new IllegalArgumentException("falta la columna " + campo + " en el encabezado: " + encabezado);
            }
        }
        return indices;
    }
}
