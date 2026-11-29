package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class WorkerBalanceTest {

    @Test
    void procesaTareaReproduceElCasoT101Enero() {
        // Mismos valores que RepositorioLecturasTest.conCalculadorBalanceReproduceElCasoT101Enero
        // (AC-02-2): macro 30 582,36 kWh, medidores 29 516,12 kWh, perdida 3,49 %, NORMAL.
        ExtremosMedidor macro = new ExtremosMedidor("T-101", "MACRO-T-101", true, 100_000.00, 130_582.36, 2);
        ExtremosMedidor sm1 = new ExtremosMedidor("T-101", "SM-0001", false, 4_411.12, 19_411.12, 2);
        ExtremosMedidor sm2 = new ExtremosMedidor("T-101", "SM-0002", false, 800.00, 15_316.12, 2);
        Tarea tarea = new Tarea("T-101", 1, macro, List.of(sm1, sm2));

        ResultadoBalance resultado = new WorkerBalance().procesarTarea(tarea);

        assertEquals("T-101", resultado.transformerId());
        assertEquals(1, resultado.mes());
        assertEquals(30_582.36, resultado.energiaMacroKwh(), 1e-6);
        assertEquals(29_516.12, resultado.energiaMedidoresKwh(), 1e-6);
        assertEquals(3.49, resultado.perdidaPct(), 0.05);
        assertEquals(ClaseRiesgo.NORMAL, resultado.clase());
    }

    @Test
    void unTransformadorSinMedidoresDaPerdidaDelCienPorciento() {
        ExtremosMedidor macro = new ExtremosMedidor("T-200", "MACRO-T-200", true, 0, 1000, 2);
        Tarea tarea = new Tarea("T-200", 5, macro, List.of());

        ResultadoBalance resultado = new WorkerBalance().procesarTarea(tarea);

        assertEquals(0.0, resultado.energiaMedidoresKwh(), 1e-9);
        assertEquals(ClaseRiesgo.ALTO_RIESGO, resultado.clase());
    }

    @Test
    void ejecutarProcesaTodasLasTareasDeLaColaYNotificaCadaResultado() {
        ExtremosMedidor macro1 = new ExtremosMedidor("T-101", "MACRO-T-101", true, 0, 100, 2);
        ExtremosMedidor macro2 = new ExtremosMedidor("T-102", "MACRO-T-102", true, 0, 200, 2);
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(
                new Tarea("T-101", 1, macro1, List.of()),
                new Tarea("T-102", 1, macro2, List.of())), 60_000);
        List<ResultadoBalance> recibidos = new ArrayList<>();

        int procesadas = new WorkerBalance().ejecutar(cola, recibidos::add);

        assertEquals(2, procesadas);
        assertEquals(2, recibidos.size());
        assertFalse(cola.quedanTareas());
    }
}
