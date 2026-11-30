package com.icesi.smartgrid.monolito.ingesta;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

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
