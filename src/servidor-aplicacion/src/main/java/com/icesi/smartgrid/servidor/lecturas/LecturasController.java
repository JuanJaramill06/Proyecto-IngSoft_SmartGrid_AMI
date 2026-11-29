package com.icesi.smartgrid.servidor.lecturas;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.servidor.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

/** CUC "Consultar transformadores y lecturas del piloto" (spec 08 P0, rol ANALISTA). Misma API que el monolito (RF-13). */
@RestController
public class LecturasController {

    static final int LIMITE_POR_DEFECTO = 500;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record LecturaJson(String meterId, String transformerId, Instant timestamp, double voltageRms,
                              double activePower, double cumulativeKwh, String eventCode) {
        static LecturaJson de(Datagrama d) {
            return new LecturaJson(d.meterId(), d.transformerId(), d.timestamp(), d.voltageRms(), d.activePower(),
                    d.cumulativeKwh(), d.eventCode());
        }
    }

    private final RepositorioLecturas lecturas;

    public LecturasController(RepositorioLecturas lecturas) {
        this.lecturas = lecturas;
    }

    /** {@code GET /api/transformadores/{id}/lecturas?desde=...&hasta=...&limite=500} (desde incluido, hasta excluido). */
    @GetMapping("/api/transformadores/{id}/lecturas")
    public List<LecturaJson> lecturas(@PathVariable String id, @RequestParam String desde, @RequestParam String hasta,
                                      @RequestParam(defaultValue = "" + LIMITE_POR_DEFECTO) int limite) {
        if (limite <= 0) {
            throw new SolicitudInvalidaException(List.of("limite debe ser positivo"));
        }
        Instant d = parsear(desde, "desde");
        Instant h = parsear(hasta, "hasta");
        return lecturas.deTransformador(id, d, h, limite).stream().map(LecturaJson::de).toList();
    }

    /** Mismos formatos que acepta el contrato (con o sin zona; sin zona se asume UTC, RNF-05). */
    private static Instant parsear(String texto, String campo) {
        String limpio = texto.trim().replace(' ', 'T');
        try {
            return OffsetDateTime.parse(limpio).toInstant();
        } catch (DateTimeParseException conZona) {
            try {
                return LocalDateTime.parse(limpio).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException sinZona) {
                throw new SolicitudInvalidaException(List.of(campo + " no es ISO-8601 (ej. 2025-01-01T00:00:00Z): " + texto));
            }
        }
    }
}
