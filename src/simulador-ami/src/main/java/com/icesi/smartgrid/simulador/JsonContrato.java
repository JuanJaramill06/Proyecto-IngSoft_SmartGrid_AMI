package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

/**
 * Arma a mano el JSON del contrato R12 (docs/specs/01-contrato-datagrama.md): los campos y el
 * snake_case son fijos, asi que no hace falta traer Jackson solo para esto en un modulo sin
 * Spring.
 */
public final class JsonContrato {

    private JsonContrato() {
    }

    /** {@code POST /api/datagramas}: telemetria de un medidor o macromedidor. */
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

    /** {@code POST /api/eventos}: evento de campo de una terminal portatil (RF-19b). */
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
