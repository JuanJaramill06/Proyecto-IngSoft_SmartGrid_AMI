package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.dominio.Circuito;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;
import com.icesi.smartgrid.nucleo.dominio.Transformador;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaestroAnaliticaOrquestacionTest {

    private TopologiaEnMemoria topologiaConDosTransformadoresEnUnCircuito() {
        return new TopologiaEnMemoria(
                List.of(new Circuito("C-1", "Circuito 1", "norte")),
                List.of(
                        new Transformador("T-101", "T101", "C-1", 0, 0, "norte"),
                        new Transformador("T-102", "T102", "C-1", 0, 0, "norte")),
                List.of());
    }

    private Tarea tarea(String transformerId, int mes, double minMacro, double maxMacro) {
        ExtremosMedidor macro = new ExtremosMedidor(transformerId, "MACRO-" + transformerId, true, minMacro, maxMacro, 2);
        return new Tarea(transformerId, mes, macro, List.of());
    }

    @Test
    void ejecutarMesConVariosWorkersConsolidaPorCircuito() {
        List<Tarea> tareas = List.of(tarea("T-101", 1, 0, 100), tarea("T-102", 1, 0, 200));

        ResultadoMes resultado = MaestroAnalitica.ejecutarMes(
                1, tareas, 3, topologiaConDosTransformadoresEnUnCircuito(), 500);

        assertEquals(2, resultado.transformadores().size());
        assertEquals(1, resultado.circuitos().size());
        ResultadoBalanceCircuito circuito = resultado.circuitos().get(0);
        assertEquals("C-1", circuito.circuitoId());
        assertEquals(300.0, circuito.energiaMacroKwh(), 1e-9);
    }

    @Test
    void unaTareaNoConfirmadaPorUnWorkerCaidoSeCompletaDeTodosModos() {
        // RF-29/AC-07-3: simula que un worker tomo la tarea de T-101 y se cayo antes de
        // confirmarla (nunca llama a addPartialResult). El resultado final debe tener
        // exactamente una fila por transformador, sin perder ni duplicar nada.
        List<Tarea> tareas = List.of(tarea("T-101", 1, 0, 100), tarea("T-102", 1, 0, 200));
        ColaTrabajos cola = new ColaTrabajosEnMemoria(tareas, 10);
        ColaTrabajos.Entrega tomadaPorElWorkerQueMuere = cola.obtenerTarea();
        assertEquals("T-101", tomadaPorElWorkerQueMuere.tarea().transformerId());
        // No se confirma: el worker "murio" con la tarea en la mano.

        List<ResultadoBalance> resultados = MaestroAnalitica.ejecutarConCola(cola, 2);

        assertEquals(2, resultados.size());
        assertEquals(List.of("T-101", "T-102"),
                resultados.stream().map(ResultadoBalance::transformerId).sorted().toList());
    }

    @Test
    void rechazaNumeroDeWorkersNoPositivo() {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(), 1000);
        assertThrows(IllegalArgumentException.class, () -> MaestroAnalitica.ejecutarConCola(cola, 0));
    }

    @Test
    void sinTareasNoProduceCircuitos() {
        ResultadoMes resultado = MaestroAnalitica.ejecutarMes(
                1, List.of(), 2, topologiaConDosTransformadoresEnUnCircuito(), 500);

        assertTrue(resultado.transformadores().isEmpty());
        assertTrue(resultado.circuitos().isEmpty());
    }

    @Test
    void unTransformadorSinCircuitoConocidoNoEntraEnLaConsolidacion() {
        TopologiaEnMemoria topologiaVacia = TopologiaEnMemoria.vacia();
        List<Tarea> tareas = List.of(tarea("T-999", 1, 0, 50));

        ResultadoMes resultado = MaestroAnalitica.ejecutarMes(1, tareas, 1, topologiaVacia, 500);

        assertEquals(1, resultado.transformadores().size());
        assertTrue(resultado.circuitos().isEmpty());
    }
}
