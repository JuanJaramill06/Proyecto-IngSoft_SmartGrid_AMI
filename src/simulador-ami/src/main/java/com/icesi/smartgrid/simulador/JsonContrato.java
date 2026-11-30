package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

public final class JsonContrato {

    private JsonContrato() {
    }

    public static String deDatagrama(Datagrama d) {
        return "{\"meter_id\":" + cadena(d.meterId())
                + ",\"transformer_id\":" + cadena(d.transformerId())
                + ",\"timestamp\":" + cadena(d.timestamp().toString())
                + ",\"voltage_rms\":" + d.voltageRms()
                + ",\"active_power\":" + d.activePower()
                + ",\"cumulative_kwh\":" + d.cumulativeKwh()
                + ",\"event_code\":" + cadena(d.eventCode())
                + "}";
    }

    public static String deEventoCampo(Datagrama d, String origen, String descripcion) {
        return "{\"meter_id\":" + cadena(d.meterId())
                + ",\"transformer_id\":" + cadena(d.transformerId())
                + ",\"timestamp\":" + cadena(d.timestamp().toString())
                + ",\"event_code\":" + cadena(d.eventCode())
                + ",\"origen\":" + cadena(origen)
                + ",\"descripcion\":" + (descripcion == null ? "null" : cadena(descripcion))
                + "}";
    }

    private static String cadena(String valor) {
        return "\"" + valor.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
