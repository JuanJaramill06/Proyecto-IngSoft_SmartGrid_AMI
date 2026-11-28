package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColaDeTareasTest {

    private Tarea tarea(String transformerId) {
        ExtremosMedidor macro = new ExtremosMedidor(transformerId, "MACRO-" + transformerId, true, 0, 100, 2);
        return new Tarea(transformerId, 1, macro, List.of());
    }

    @Test
    void entregaCadaTareaUnaSolaVez() {
        ColaDeTareas cola = new ColaDeTareas(List.of(tarea("T-101"), tarea("T-102")), 1000);

        ColaDeTareas.Entrega primera = cola.obtenerTarea();
        ColaDeTareas.Entrega segunda = cola.obtenerTarea();

        assertEquals("T-101", primera.tarea().transformerId());
        assertEquals("T-102", segunda.tarea().transformerId());
        assertNull(cola.obtenerTarea(), "ya no quedan tareas pendientes");
    }

    @Test
    void confirmarTareaLaSacaDeEnCurso() {
        ColaDeTareas cola = new ColaDeTareas(List.of(tarea("T-101")), 1000);
        ColaDeTareas.Entrega entrega = cola.obtenerTarea();

        cola.confirmarTarea(entrega.id());

        assertFalse(cola.quedanTareas());
    }

    @Test
    void unaTareaSinConfirmarSeReasignaTrasElPlazo() throws InterruptedException {
        ColaDeTareas cola = new ColaDeTareas(List.of(tarea("T-101")), 5);
        ColaDeTareas.Entrega original = cola.obtenerTarea();
        assertNull(cola.obtenerTarea());

        Thread.sleep(20);
        int reasignadas = cola.reasignarVencidas();

        assertEquals(1, reasignadas);
        ColaDeTareas.Entrega reasignada = cola.obtenerTarea();
        assertEquals(original.tarea().transformerId(), reasignada.tarea().transformerId());
    }

    @Test
    void reasignarVencidasNoTocaLasQueAunTienenPlazo() {
        ColaDeTareas cola = new ColaDeTareas(List.of(tarea("T-101")), 60_000);
        cola.obtenerTarea();

        assertEquals(0, cola.reasignarVencidas());
        assertTrue(cola.quedanTareas());
    }

    @Test
    void rechazaPlazoNoPositivo() {
        assertThrows(IllegalArgumentException.class, () -> new ColaDeTareas(List.of(), 0));
    }

    @Test
    void colaVaciaNoTieneTareasPendientes() {
        ColaDeTareas cola = new ColaDeTareas(List.of(), 1000);
        assertFalse(cola.quedanTareas());
        assertNull(cola.obtenerTarea());
    }
}
