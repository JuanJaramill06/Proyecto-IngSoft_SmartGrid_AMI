package com.icesi.smartgrid.simulador;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgramadorTasaTest {

    @Test
    void intervaloNanosEsElInversoDeLaTasa() {
        assertEquals(1_000_000_000L, ProgramadorTasa.intervaloNanos(1));
        assertEquals(10_000_000L, ProgramadorTasa.intervaloNanos(100));
    }

    @Test
    void rechazaTasaNoPositiva() {
        assertThrows(IllegalArgumentException.class, () -> ProgramadorTasa.intervaloNanos(0));
    }

    @Test
    void totalMensajesEsperadosRedondea() {
        assertEquals(1440, ProgramadorTasa.totalMensajesEsperados(24, 60));
        assertEquals(150000, ProgramadorTasa.totalMensajesEsperados(2500, 60));
    }

    @Test
    void tasaRealSeCalculaSobreElTiempoTranscurrido() {
        double tasa = ProgramadorTasa.tasaReal(100, 1_000_000_000L);
        assertEquals(100.0, tasa, 0.0001);
    }

    @Test
    void dentroDeToleranciaAceptaHasta5PorCiento() {
        assertTrue(ProgramadorTasa.dentroDeTolerancia(100, 95));
        assertTrue(ProgramadorTasa.dentroDeTolerancia(100, 105));
        assertFalse(ProgramadorTasa.dentroDeTolerancia(100, 94));
        assertFalse(ProgramadorTasa.dentroDeTolerancia(100, 106));
    }
}
