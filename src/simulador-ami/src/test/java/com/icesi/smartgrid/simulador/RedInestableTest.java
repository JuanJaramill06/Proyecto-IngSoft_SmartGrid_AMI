package com.icesi.smartgrid.simulador;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedInestableTest {

    @Test
    void pctCeroNuncaFalla() {
        RedInestable red = new RedInestable(0, 1L, 10);
        for (int i = 0; i < 50; i++) {
            assertDoesNotThrow(red::antesDeEnviar);
        }
    }

    @Test
    void pctUnoDescartaAlMenosUnaVezEn50Intentos() {
        RedInestable red = new RedInestable(1, 5L, 2);
        int descartes = 0;
        for (int i = 0; i < 50; i++) {
            try {
                red.antesDeEnviar();
            } catch (IOException descartado) {
                descartes++;
            }
        }
        assertTrue(descartes > 0, "con pct=1 deberia haber al menos un descarte en 50 intentos");
    }

    @Test
    void rechazaPctFueraDeRango() {
        assertThrowsExactly(IllegalArgumentException.class, () -> new RedInestable(-0.1, 1L, 10));
        assertThrowsExactly(IllegalArgumentException.class, () -> new RedInestable(1.1, 1L, 10));
    }
}
