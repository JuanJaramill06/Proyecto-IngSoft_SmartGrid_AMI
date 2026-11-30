package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircuitoTransformadorMedidorTest {

    @Test
    void circuitoGuardaSusCampos() {
        Circuito circuito = new Circuito("C-01", "Circuito Norte", "NORTE");
        assertEquals("C-01", circuito.id());
        assertEquals("Circuito Norte", circuito.nombre());
        assertEquals("NORTE", circuito.zona());
    }

    @Test
    void circuitoSinIdLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class, () -> new Circuito(null, "Circuito Norte", "NORTE"));
    }

    @Test
    void circuitoSinZonaLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class, () -> new Circuito("C-01", "Circuito Norte", null));
    }

    @Test
    void transformadorGuardaSusCampos() {
        Transformador transformador = new Transformador("T-101", "Trafo 101", "C-01", 3.45, -76.5, "NORTE");
        assertEquals("T-101", transformador.id());
        assertEquals("C-01", transformador.circuitoId());
        assertEquals("NORTE", transformador.zona());
    }

    @Test
    void transformadorSinCircuitoIdLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> new Transformador("T-101", "Trafo 101", null, 3.45, -76.5, "NORTE"));
    }

    @Test
    void medidorGuardaSusCamposYDistingueMacromedidor() {
        Medidor macro = new Medidor("MACRO-T-101", "T-101", true);
        Medidor normal = new Medidor("SM-0001", "T-101", false);

        assertTrue(macro.esMacro());
        assertFalse(normal.esMacro());
        assertEquals("T-101", macro.transformerId());
    }

    @Test
    void medidorSinTransformerIdLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class, () -> new Medidor("SM-0001", null, false));
    }
}
