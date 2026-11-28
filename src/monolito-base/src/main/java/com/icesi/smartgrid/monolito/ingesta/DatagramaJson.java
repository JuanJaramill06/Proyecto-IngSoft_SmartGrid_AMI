package com.icesi.smartgrid.monolito.ingesta;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * Datagrama tal como llega por HTTP (contrato R12, docs/specs/01-contrato-datagrama.md):
 * <pre>
 * {"meter_id":"SM-0001","transformer_id":"T-101","timestamp":"2025-01-01T00:00:30",
 *  "voltage_rms":119.6,"active_power":0.863,"cumulative_kwh":4411.13,"event_code":"NORMAL"}
 * </pre>
 * Todo es opcional a nivel de JSON (tipos envoltorio y String): asi un campo ausente o mal
 * escrito se reporta como motivo de rechazo (RF-01), en vez de un error generico.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record DatagramaJson(
        String meterId,
        String transformerId,
        String timestamp,
        Double voltageRms,
        Double activePower,
        Double cumulativeKwh,
        String eventCode
) {
}
