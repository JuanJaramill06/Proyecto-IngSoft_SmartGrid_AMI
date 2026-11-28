package com.icesi.smartgrid.monolito.ingesta;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * Evento reportado desde campo ({@code POST /api/eventos}, spec 08): una terminal portatil
 * ({@code TERM-xxx}) o un tecnico de cuadrilla. Usa los mismos nombres del contrato R12 mas
 * el origen y una descripcion libre opcional (p. ej. "sello roto").
 */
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
