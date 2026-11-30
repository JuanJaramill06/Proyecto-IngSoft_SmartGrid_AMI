package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopologiaEnMemoriaTest {

    private TopologiaEnMemoria topologiaDeEjemplo() {
        Circuito circuito = new Circuito("C-01", "Circuito Norte", "NORTE");
        Transformador transformador = new Transformador("T-101", "Trafo 101", "C-01", 3.45, -76.5, "NORTE");
        Medidor macromedidor = new Medidor("MACRO-T-101", "T-101", true);
        Medidor medidor = new Medidor("SM-0001", "T-101", false);

        return new TopologiaEnMemoria(List.of(circuito), List.of(transformador), List.of(macromedidor, medidor));
    }

    @Test
    void existeTransformadorEsVerdaderoParaUnoCargado() {
        assertTrue(topologiaDeEjemplo().existeTransformador("T-101"));
    }

    @Test
    void existeTransformadorEsFalsoParaUnoNoCargado() {
        assertFalse(topologiaDeEjemplo().existeTransformador("T-999"));
    }

    @Test
    void circuitoDelTransformadorDevuelveElCircuitoCorrecto() {
        assertEquals(Optional.of("C-01"), topologiaDeEjemplo().circuitoDelTransformador("T-101"));
    }

    @Test
    void circuitoDelTransformadorEsVacioSiElTransformadorNoExiste() {
        assertEquals(Optional.empty(), topologiaDeEjemplo().circuitoDelTransformador("T-999"));
    }

    @Test
    void zonaDelTransformadorDevuelveLaZonaCorrecta() {
        assertEquals(Optional.of("NORTE"), topologiaDeEjemplo().zonaDelTransformador("T-101"));
    }

    @Test
    void medidorYTransformadorYCircuitoSeConsultanPorId() {
        TopologiaEnMemoria topologia = topologiaDeEjemplo();
        assertTrue(topologia.medidor("SM-0001").isPresent());
        assertTrue(topologia.transformador("T-101").isPresent());
        assertTrue(topologia.circuito("C-01").isPresent());
    }

    @Test
    void totalesReflejanLoCargado() {
        TopologiaEnMemoria topologia = topologiaDeEjemplo();
        assertEquals(1, topologia.totalCircuitos());
        assertEquals(1, topologia.totalTransformadores());
        assertEquals(2, topologia.totalMedidores());
    }

    @Test
    void vaciaNoExisteNingunTransformador() {
        TopologiaEnMemoria vacia = TopologiaEnMemoria.vacia();
        assertFalse(vacia.existeTransformador("T-101"));
        assertEquals(0, vacia.totalTransformadores());
    }

    @Test
    void construirConColeccionNulaLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class, () -> new TopologiaEnMemoria(null, List.of(), List.of()));
    }
}
