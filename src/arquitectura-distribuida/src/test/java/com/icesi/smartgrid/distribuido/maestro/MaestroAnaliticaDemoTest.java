package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MaestroAnaliticaDemoTest {

    private ExtremosMedidor extremo(String transformerId, String meterId, boolean esMacro) {
        return new ExtremosMedidor(transformerId, meterId, esMacro, 0, 100, 2);
    }

    @Test
    void conservaSoloLosPrimerosNTransformadoresDistintos() {
        List<ExtremosMedidor> extremos = List.of(
                extremo("T-101", "MACRO-T-101", true),
                extremo("T-101", "SM-0001", false),
                extremo("T-102", "MACRO-T-102", true),
                extremo("T-102", "SM-0002", false),
                extremo("T-103", "MACRO-T-103", true));

        List<ExtremosMedidor> limitados = MaestroAnalitica.limitarATransformadores(extremos, 2);

        assertEquals(4, limitados.size());
        assertEquals(List.of("T-101", "T-101", "T-102", "T-102"),
                limitados.stream().map(ExtremosMedidor::transformerId).toList());
    }

    @Test
    void siHayMenosTransformadoresQueElLimiteLosConservaATodos() {
        List<ExtremosMedidor> extremos = List.of(extremo("T-101", "MACRO-T-101", true));

        assertEquals(1, MaestroAnalitica.limitarATransformadores(extremos, 5).size());
    }

    @Test
    void rechazaLimiteNoPositivo() {
        assertThrows(IllegalArgumentException.class,
                () -> MaestroAnalitica.limitarATransformadores(List.of(), 0));
    }
}
