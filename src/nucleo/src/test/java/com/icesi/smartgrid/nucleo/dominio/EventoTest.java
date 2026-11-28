package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EventoTest {

    private static final Instant AHORA = Instant.parse("2025-01-01T00:00:00Z");

    @Test
    void deTelemetriaNoTieneDescripcion() {
        Evento evento = Evento.deTelemetria("SM-0001", "T-101", AHORA, CatalogoEventos.VOLTAGE_SAG);
        assertEquals(OrigenEvento.TELEMETRIA, evento.origen());
        assertNull(evento.descripcion());
    }

    @Test
    void deCuadrillaGuardaLaDescripcion() {
        Evento evento = Evento.deCuadrilla("TERM-001", "T-101", AHORA, CatalogoEventos.TAMPER_ALARM, "fraude detectado en terreno");
        assertEquals(OrigenEvento.CUADRILLA, evento.origen());
        assertEquals("fraude detectado en terreno", evento.descripcion());
    }

    @Test
    void camposObligatoriosNulosLanzanExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> new Evento(null, "T-101", AHORA, CatalogoEventos.NORMAL, OrigenEvento.TELEMETRIA, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Evento("SM-0001", "T-101", null, CatalogoEventos.NORMAL, OrigenEvento.TELEMETRIA, null));
    }
}
