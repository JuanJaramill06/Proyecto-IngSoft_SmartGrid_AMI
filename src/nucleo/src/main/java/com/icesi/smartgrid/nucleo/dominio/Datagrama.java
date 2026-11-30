package com.icesi.smartgrid.nucleo.dominio;

import java.time.Instant;

public record Datagrama(
        String meterId,
        String transformerId,
        Instant timestamp,
        double voltageRms,
        double activePower,
        double cumulativeKwh,
        String eventCode,
        String circuitoId,
        String zona
) {

    public Datagrama {
        if (meterId == null || transformerId == null || eventCode == null) {
            throw new IllegalArgumentException("meterId, transformerId y eventCode son obligatorios");
        }
    }

    public static Datagrama deContrato(String meterId, String transformerId, Instant timestamp,
                                        double voltageRms, double activePower, double cumulativeKwh,
                                        String eventCode) {
        return new Datagrama(meterId, transformerId, timestamp, voltageRms, activePower, cumulativeKwh,
                eventCode, null, null);
    }

    public Datagrama enriquecido(String circuitoId, String zona) {
        return new Datagrama(meterId, transformerId, timestamp, voltageRms, activePower, cumulativeKwh,
                eventCode, circuitoId, zona);
    }

    public TipoDispositivo tipoDispositivo() {
        return TipoDispositivo.deducir(meterId);
    }

    public String claveIdempotencia() {
        return meterId + "|" + timestamp;
    }
}
