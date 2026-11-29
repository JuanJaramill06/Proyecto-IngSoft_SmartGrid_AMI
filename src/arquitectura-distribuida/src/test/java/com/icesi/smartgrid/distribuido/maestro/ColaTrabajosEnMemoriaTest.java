package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColaTrabajosEnMemoriaTest {

    private Tarea tarea(String transformerId) {
        ExtremosMedidor macro = new ExtremosMedidor(transformerId, "MACRO-" + transformerId, true, 0, 100, 2);
        return new Tarea(transformerId, 1, macro, List.of());
    }

    @Test
    void entregaCadaTareaUnaSolaVez() {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(tarea("T-101"), tarea("T-102")), 1000);

        ColaTrabajos.Entrega primera = cola.obtenerTarea();
        ColaTrabajos.Entrega segunda = cola.obtenerTarea();

        assertEquals("T-101", primera.tarea().transformerId());
        assertEquals("T-102", segunda.tarea().transformerId());
        assertNull(cola.obtenerTarea(), "ya no quedan tareas pendientes");
    }

    @Test
    void confirmarTareaLaSacaDeEnCurso() {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(tarea("T-101")), 1000);
        ColaTrabajos.Entrega entrega = cola.obtenerTarea();

        cola.confirmarTarea(entrega.id());

        assertFalse(cola.quedanTareas());
    }

    @Test
    void unaTareaSinConfirmarSeReasignaTrasElPlazo() throws InterruptedException {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(tarea("T-101")), 5);
        ColaTrabajos.Entrega original = cola.obtenerTarea();
        assertNull(cola.obtenerTarea());

        Thread.sleep(20);
        int reasignadas = cola.reasignarVencidas();

        assertEquals(1, reasignadas);
        ColaTrabajos.Entrega reasignada = cola.obtenerTarea();
        assertEquals(original.tarea().transformerId(), reasignada.tarea().transformerId());
    }

    @Test
    void reasignarVencidasNoTocaLasQueAunTienenPlazo() {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(tarea("T-101")), 60_000);
        cola.obtenerTarea();

        assertEquals(0, cola.reasignarVencidas());
        assertTrue(cola.quedanTareas());
    }

    @Test
    void unaConfirmacionTardiaDeUnaTareaYaReencoladaLaTerminaIgual() throws InterruptedException {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(tarea("T-101")), 5);
        ColaTrabajos.Entrega entrega = cola.obtenerTarea();
        Thread.sleep(20);
        assertEquals(1, cola.reasignarVencidas());   // vencio: vuelve a pendientes

        cola.confirmarTarea(entrega.id());           // el worker lento confirma tarde

        assertFalse(cola.quedanTareas(), "el resultado tardio es valido: no hay que rehacerla");
        assertNull(cola.obtenerTarea());
    }

    @Test
    void rechazaPlazoNoPositivo() {
        assertThrows(IllegalArgumentException.class, () -> new ColaTrabajosEnMemoria(List.of(), 0));
    }

    @Test
    void colaVaciaNoTieneTareasPendientes() {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(List.of(), 1000);
        assertFalse(cola.quedanTareas());
        assertNull(cola.obtenerTarea());
    }
}
