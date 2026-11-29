package com.icesi.smartgrid.nucleo.dominio;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Encabezados del CSV de telemetria (RF-09b, RF-17). El contrato del datagrama (docs/specs/01)
 * usa nombres en ingles, pero el dataset entregado por los profesores
 * ({@code telemetria_ami_piloto.csv}) los trae en español:
 * {@code meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento}.
 * Esta clase acepta cualquiera de las dos formas y devuelve la posicion de cada campo del contrato.
 */
public final class ColumnasDataset {

    /** Campos del contrato, en el orden del datagrama R12. */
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

    /**
     * @param encabezado primera linea del CSV
     * @return campo del contrato -> indice de columna
     * @throws IllegalArgumentException si el encabezado falta o no trae algun campo del contrato
     */
    public static Map<String, Integer> indexar(String encabezado) {
        if (encabezado == null || encabezado.isBlank()) {
            throw new IllegalArgumentException("el CSV no tiene encabezado");
        }
        String[] nombres = encabezado.replace("﻿", "").split(",");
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
