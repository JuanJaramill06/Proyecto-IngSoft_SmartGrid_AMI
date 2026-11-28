package com.icesi.smartgrid.simulador;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParametrosSimulacionTest {

    @Test
    void parseaFlagsBasicas() {
        ParametrosSimulacion p = ParametrosSimulacion.deArgumentos(new String[] {
                "--modo", "CONTINUO", "--tasa", "50", "--duracion", "30",
                "--pct-criticos", "0.1", "--medidores", "20", "--macros", "2",
                "--terminales", "3", "--destino", "http://localhost:8081", "--semilla", "7"
        });
        assertEquals(ParametrosSimulacion.Modo.CONTINUO, p.modo());
        assertEquals(50.0, p.tasaMsgPorSegundo());
        assertEquals(30, p.duracionSegundos());
        assertEquals(0.1, p.pctCriticos());
        assertEquals(20, p.numMedidores());
        assertEquals(2, p.numMacros());
        assertEquals(3, p.numTerminales());
        assertEquals("http://localhost:8081", p.destino());
        assertEquals(7, p.semilla());
    }

    @Test
    void modoRafagaUsaLaTasaDelQaw1PorDefecto() {
        ParametrosSimulacion p = ParametrosSimulacion.deArgumentos(new String[] {
                "--modo", "RAFAGA", "--duracion", "60", "--destino", "http://localhost:8081"
        });
        assertEquals(2500.0, p.tasaMsgPorSegundo());
    }

    @Test
    void valoresPorDefectoRazonables() {
        ParametrosSimulacion p = ParametrosSimulacion.deArgumentos(new String[] {
                "--destino", "http://localhost:8081"
        });
        assertEquals(ParametrosSimulacion.Modo.CONTINUO, p.modo());
        assertEquals(24.0, p.tasaMsgPorSegundo());
        assertEquals(10, p.numMedidores());
    }

    @Test
    void rechazaTasaNoPositiva() {
        assertThrows(IllegalArgumentException.class, () -> new ParametrosSimulacion(
                ParametrosSimulacion.Modo.CONTINUO, 0, 10, 0, 1, 1, 0,
                "http://localhost:8081", 1, null, 0, "r1"));
    }

    @Test
    void rechazaPctCriticosFueraDeRango() {
        assertThrows(IllegalArgumentException.class, () -> new ParametrosSimulacion(
                ParametrosSimulacion.Modo.CONTINUO, 10, 10, 1.5, 1, 1, 0,
                "http://localhost:8081", 1, null, 0, "r1"));
    }

    @Test
    void rechazaDestinoVacio() {
        assertThrows(IllegalArgumentException.class, () -> new ParametrosSimulacion(
                ParametrosSimulacion.Modo.CONTINUO, 10, 10, 0, 1, 1, 0,
                " ", 1, null, 0, "r1"));
    }

    @Test
    void rechazaNumeroDeDispositivosNegativo() {
        assertThrows(IllegalArgumentException.class, () -> new ParametrosSimulacion(
                ParametrosSimulacion.Modo.CONTINUO, 10, 10, 0, -1, 1, 0,
                "http://localhost:8081", 1, null, 0, "r1"));
    }
}
