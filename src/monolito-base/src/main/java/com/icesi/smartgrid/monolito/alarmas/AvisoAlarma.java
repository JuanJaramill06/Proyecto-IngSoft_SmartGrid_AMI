package com.icesi.smartgrid.monolito.alarmas;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;

import java.time.Instant;

/**
 * Carga minima que se empuja por SSE (spec 13 §2, modelo <i>push</i> liviano): lo justo para
 * mostrar la alarma; el detalle se pide por la API ({@code GET /api/alarmas}).
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record AvisoAlarma(long id, String circuitoId, String transformerId, String meterId,
                          String eventCode, Instant timestamp, Instant creadaEn) {

    public static AvisoAlarma de(AlarmaRegistrada a) {
        return new AvisoAlarma(a.id(), a.circuitoId(), a.alarma().transformerId(), a.alarma().meterId(),
                a.alarma().eventCode(), a.alarma().timestamp(), a.creadaEn());
    }
}
