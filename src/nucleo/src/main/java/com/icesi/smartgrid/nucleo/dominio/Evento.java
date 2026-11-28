package com.icesi.smartgrid.nucleo.dominio;

import java.time.Instant;

/**
 * Evento distinto de NORMAL (docs/specs/03-base-de-datos.md, tabla {@code evento}; CUC
 * "Registrar evento"). {@code descripcion} solo aplica a reportes de cuadrilla y puede ser nula.
 */
public record Evento(
        String meterId,
        String transformerId,
        Instant timestamp,
        String eventCode,
        OrigenEvento origen,
        String descripcion
) {

    public Evento {
        if (meterId == null || transformerId == null || timestamp == null || eventCode == null || origen == null) {
            throw new IllegalArgumentException("meterId, transformerId, timestamp, eventCode y origen son obligatorios");
        }
    }

    /** Evento que llega por la telemetria de un medidor/macromedidor (sin descripcion). */
    public static Evento deTelemetria(String meterId, String transformerId, Instant timestamp, String eventCode) {
        return new Evento(meterId, transformerId, timestamp, eventCode, OrigenEvento.TELEMETRIA, null);
    }

    /** CUC: Registrar evento de cuadrilla, con descripcion del reporte. */
    public static Evento deCuadrilla(String meterId, String transformerId, Instant timestamp, String eventCode,
                                      String descripcion) {
        return new Evento(meterId, transformerId, timestamp, eventCode, OrigenEvento.CUADRILLA, descripcion);
    }
}
