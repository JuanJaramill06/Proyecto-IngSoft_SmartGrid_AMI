package com.icesi.smartgrid.nucleo.dominio;

import java.time.Instant;

public record Alarma(
        String meterId,
        String transformerId,
        Instant timestamp,
        String eventCode,
        EstadoAlarma estado,
        String atendidaPor
) {

    public Alarma {
        if (meterId == null || transformerId == null || timestamp == null || eventCode == null || estado == null) {
            throw new IllegalArgumentException("meterId, transformerId, timestamp, eventCode y estado son obligatorios");
        }
        if (estado != EstadoAlarma.NUEVA && atendidaPor == null) {
            throw new IllegalArgumentException("una alarma " + estado + " debe tener atendidaPor");
        }
        if (estado == EstadoAlarma.NUEVA && atendidaPor != null) {
            throw new IllegalArgumentException("una alarma NUEVA no debe tener atendidaPor");
        }
    }

    public static Alarma nueva(String meterId, String transformerId, Instant timestamp, String eventCode) {
        return new Alarma(meterId, transformerId, timestamp, eventCode, EstadoAlarma.NUEVA, null);
    }

    public Alarma atender(String usuario) {
        if (usuario == null) {
            throw new IllegalArgumentException("usuario es obligatorio para atender la alarma");
        }
        return new Alarma(meterId, transformerId, timestamp, eventCode, EstadoAlarma.ATENDIDA, usuario);
    }
}
