package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClaseRiesgoTest {

    @ParameterizedTest
    @ValueSource(doubles = {0, 5, 9.99})
    void perdidaPorDebajoDelUmbralEsNormal(double perdidaPct) {
        assertEquals(ClaseRiesgo.NORMAL, ClaseRiesgo.clasificar(perdidaPct));
    }

    @ParameterizedTest
    @ValueSource(doubles = {10, 10.01, 50})
    void perdidaEnOSobreElUmbralEsAltoRiesgo(double perdidaPct) {
        assertEquals(ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.clasificar(perdidaPct));
    }

    @Test
    void elUmbralEsDiezPorciento() {
        assertEquals(10.0, ClaseRiesgo.UMBRAL_ALTO_RIESGO_PCT);
    }
}
