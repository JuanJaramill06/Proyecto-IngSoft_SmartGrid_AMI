package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TipoDispositivoTest {

    @ParameterizedTest
    @CsvSource({
            "SM-0001,SMART_METER",
            "MACRO-T-001,MACROMEDIDOR",
            "TERM-001,TERMINAL_CAMPO"
    })
    void deducirReconoceLosTresTiposDelContrato(String meterId, TipoDispositivo esperado) {
        assertEquals(esperado, TipoDispositivo.deducir(meterId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SM-1", "ABC-0001", "", "MACRO-T-01"})
    void deducirDevuelveNuloParaFormatosQueNoCoincidenConNingunPatron(String meterId) {
        assertNull(TipoDispositivo.deducir(meterId));
    }

    @Test
    void deducirDevuelveNuloParaNulo() {
        assertNull(TipoDispositivo.deducir(null));
    }
}
