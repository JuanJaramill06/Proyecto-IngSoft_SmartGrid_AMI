package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AlarmaTest {

    private static final Instant AHORA = Instant.parse("2025-01-01T00:00:00Z");

    @Test
    void nuevaEmpiezaSinAtender() {
        Alarma alarma = Alarma.nueva("MACRO-T-101", "T-101", AHORA, CatalogoEventos.LAST_GASP);
        assertEquals(EstadoAlarma.NUEVA, alarma.estado());
        assertNull(alarma.atendidaPor());
    }

    @Test
    void atenderDevuelveUnaCopiaAtendidaPorElUsuario() {
        Alarma nueva = Alarma.nueva("MACRO-T-101", "T-101", AHORA, CatalogoEventos.LAST_GASP);
        Alarma atendida = nueva.atender("op01");

        assertEquals(EstadoAlarma.ATENDIDA, atendida.estado());
        assertEquals("op01", atendida.atendidaPor());
        // la original no cambia (inmutabilidad)
        assertEquals(EstadoAlarma.NUEVA, nueva.estado());
    }

    @Test
    void atenderSinUsuarioLanzaExcepcion() {
        Alarma nueva = Alarma.nueva("MACRO-T-101", "T-101", AHORA, CatalogoEventos.LAST_GASP);
        assertThrows(IllegalArgumentException.class, () -> nueva.atender(null));
    }

    @Test
    void construirAtendidaSinUsuarioLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> new Alarma("MACRO-T-101", "T-101", AHORA, CatalogoEventos.LAST_GASP, EstadoAlarma.ATENDIDA, null));
    }

    @Test
    void construirNuevaConUsuarioLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> new Alarma("MACRO-T-101", "T-101", AHORA, CatalogoEventos.LAST_GASP, EstadoAlarma.NUEVA, "op01"));
    }
}
