package com.icesi.smartgrid.nucleo.dominio;

import java.time.Instant;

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

    public static Evento deTelemetria(String meterId, String transformerId, Instant timestamp, String eventCode) {
        return new Evento(meterId, transformerId, timestamp, eventCode, OrigenEvento.TELEMETRIA, null);
    }

    public static Evento deCuadrilla(String meterId, String transformerId, Instant timestamp, String eventCode,
                                      String descripcion) {
        return new Evento(meterId, transformerId, timestamp, eventCode, OrigenEvento.CUADRILLA, descripcion);
    }
}
