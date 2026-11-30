package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResultadoBalanceTest {

    @Test
    void guardaSusCampos() {
        ResultadoBalance resultado = new ResultadoBalance("T-101", 1, 1000, 950, 50, 5.0, ClaseRiesgo.NORMAL);
        assertEquals("T-101", resultado.transformerId());
        assertEquals(1, resultado.mes());
        assertEquals(ClaseRiesgo.NORMAL, resultado.clase());
    }

    @Test
    void mesFueraDeRangoLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> new ResultadoBalance("T-101", 0, 1000, 950, 50, 5.0, ClaseRiesgo.NORMAL));
        assertThrows(IllegalArgumentException.class,
                () -> new ResultadoBalance("T-101", 13, 1000, 950, 50, 5.0, ClaseRiesgo.NORMAL));
    }

    @Test
    void circuitoConsolidadoGuardaSusCampos() {
        ResultadoBalanceCircuito consolidado = new ResultadoBalanceCircuito("C-01", 1, 3000, 2850, 150, 5.0, ClaseRiesgo.NORMAL);
        assertEquals("C-01", consolidado.circuitoId());
        assertEquals(ClaseRiesgo.NORMAL, consolidado.clase());
    }

    @Test
    void circuitoConsolidadoConMesInvalidoLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> new ResultadoBalanceCircuito("C-01", 15, 3000, 2850, 150, 5.0, ClaseRiesgo.NORMAL));
    }
}
