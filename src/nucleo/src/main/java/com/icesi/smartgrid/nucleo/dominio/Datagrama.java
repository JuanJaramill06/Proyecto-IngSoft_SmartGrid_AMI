package com.icesi.smartgrid.nucleo.dominio;

import java.time.Instant;

/**
 * Datagrama de telemetria AMI (docs/specs/01-contrato-datagrama.md, requerimiento R12).
 * {@code circuitoId} y {@code zona} son nulos hasta que el receptor los enriquece
 * (RF-01b, caso de uso "Combinar datos red"); no forman parte del contrato de entrada.
 */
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

    /** Datagrama tal como llega por el contrato R12, sin enriquecer todavia. */
    public static Datagrama deContrato(String meterId, String transformerId, Instant timestamp,
                                        double voltageRms, double activePower, double cumulativeKwh,
                                        String eventCode) {
        return new Datagrama(meterId, transformerId, timestamp, voltageRms, activePower, cumulativeKwh,
                eventCode, null, null);
    }

    /** RF-01b: Combinar datos de red (circuito y zona desde la topologia en memoria). */
    public Datagrama enriquecido(String circuitoId, String zona) {
        return new Datagrama(meterId, transformerId, timestamp, voltageRms, activePower, cumulativeKwh,
                eventCode, circuitoId, zona);
    }

    public TipoDispositivo tipoDispositivo() {
        return TipoDispositivo.deducir(meterId);
    }

    /**
     * RF-02/AC-01-2: clave de idempotencia por (meter_id, timestamp). El receptor/consumidor
     * la usa (p. ej. como restriccion unica o ON CONFLICT DO NOTHING en persistencia) para que
     * reenviar el mismo datagrama dos veces deje una sola fila; aqui solo se calcula la clave,
     * la persistencia que la hace cumplir es responsabilidad de la spec 02/03.
     */
    public String claveIdempotencia() {
        return meterId + "|" + timestamp;
    }
}
