package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaestroAnaliticaTest {

    private ExtremosMedidor extremo(String transformerId, String meterId, boolean esMacro, double min, double max) {
        return new ExtremosMedidor(transformerId, meterId, esMacro, min, max, 2);
    }

    @Test
    void creaUnaTareaPorTransformadorConSuMacroYSusMedidores() {
        List<ExtremosMedidor> extremos = List.of(
                extremo("T-101", "MACRO-T-101", true, 1000, 1100),
                extremo("T-101", "SM-0001", false, 0, 50),
                extremo("T-101", "SM-0002", false, 0, 30),
                extremo("T-102", "MACRO-T-102", true, 500, 600),
                extremo("T-102", "SM-0003", false, 0, 10));

        List<Tarea> tareas = MaestroAnalitica.crearTareas(1, extremos);

        assertEquals(2, tareas.size());
        Tarea t101 = tareas.stream().filter(t -> t.transformerId().equals("T-101")).findFirst().orElseThrow();
        assertEquals("MACRO-T-101", t101.macro().meterId());
        assertEquals(2, t101.medidores().size());
        assertEquals(1, t101.mes());
    }

    @Test
    void omiteUnTransformadorSinLecturaDeSuMacro() {
        List<ExtremosMedidor> extremos = List.of(
                extremo("T-101", "SM-0001", false, 0, 50));

        List<Tarea> tareas = MaestroAnalitica.crearTareas(1, extremos);

        assertTrue(tareas.isEmpty());
    }

    @Test
    void listaVaciaProduceNingunaTarea() {
        assertTrue(MaestroAnalitica.crearTareas(1, List.of()).isEmpty());
    }

    @Test
    void unTransformadorSinMedidoresSoloConMacroProduceUnaTareaVacia() {
        List<ExtremosMedidor> extremos = List.of(extremo("T-101", "MACRO-T-101", true, 1000, 1100));

        List<Tarea> tareas = MaestroAnalitica.crearTareas(1, extremos);

        assertEquals(1, tareas.size());
        assertTrue(tareas.get(0).medidores().isEmpty());
    }
}
