package com.icesi.smartgrid.monolito.ingesta;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record EventoCampoJson(
        String meterId,
        String transformerId,
        String timestamp,
        String eventCode,
        String origen,
        String descripcion
) {
}
