package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TareaTest {

    private ExtremosMedidor macro(String transformerId, double min, double max) {
        return new ExtremosMedidor(transformerId, "MACRO-T-" + transformerId.substring(2), true, min, max, 2);
    }

    private ExtremosMedidor medidor(String transformerId, String meterId, double min, double max) {
        return new ExtremosMedidor(transformerId, meterId, false, min, max, 2);
    }

    @Test
    void guardaUnaCopiaDeSoloLecturaDeLosMedidores() {
        List<ExtremosMedidor> medidores = new java.util.ArrayList<>(
                List.of(medidor("T-101", "SM-0001", 0, 10)));
        Tarea tarea = new Tarea("T-101", 1, macro("T-101", 0, 100), medidores);

        medidores.add(medidor("T-101", "SM-0002", 0, 20));

        assertEquals(1, tarea.medidores().size(), "la tarea no debe ver cambios posteriores a la lista original");
        assertThrows(UnsupportedOperationException.class, () -> tarea.medidores().add(medidor("T-101", "SM-0003", 0, 1)));
    }

    @Test
    void exigeTransformerIdYMacro() {
        assertThrows(IllegalArgumentException.class, () -> new Tarea(null, 1, macro("T-101", 0, 1), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Tarea("T-101", 1, null, List.of()));
    }

    @Test
    void rechazaUnMacroQueNoEsMacro() {
        assertThrows(IllegalArgumentException.class,
                () -> new Tarea("T-101", 1, medidor("T-101", "SM-0001", 0, 1), List.of()));
    }

    @Test
    void medidoresNuloSeConvierteEnListaVacia() {
        Tarea tarea = new Tarea("T-101", 1, macro("T-101", 0, 1), null);
        assertTrue(tarea.medidores().isEmpty());
    }
}
