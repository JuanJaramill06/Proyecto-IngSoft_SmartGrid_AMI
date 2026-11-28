package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneradorDispositivoTest {

    @Test
    void mismaSemillaProduceLaMismaSecuencia() {
        GeneradorDispositivo a = new GeneradorDispositivo("SM-0001", "T-101", 42L);
        GeneradorDispositivo b = new GeneradorDispositivo("SM-0001", "T-101", 42L);
        Instant t0 = Instant.parse("2025-01-01T00:00:00Z");

        for (int i = 0; i < 20; i++) {
            Datagrama da = a.siguiente(t0.plusSeconds(i));
            Datagrama db = b.siguiente(t0.plusSeconds(i));
            assertEquals(da, db);
        }
    }

    @Test
    void semillasDistintasProducenSecuenciasDistintas() {
        GeneradorDispositivo a = new GeneradorDispositivo("SM-0001", "T-101", 1L);
        GeneradorDispositivo b = new GeneradorDispositivo("SM-0001", "T-101", 2L);
        Instant t0 = Instant.parse("2025-01-01T00:00:00Z");

        assertTrue(a.siguiente(t0).cumulativeKwh() != b.siguiente(t0).cumulativeKwh());
    }

    @Test
    void cumulativeKwhEsMonotonoNoDecreciente() {
        GeneradorDispositivo gen = new GeneradorDispositivo("SM-0002", "T-101", 99L);
        Instant t0 = Instant.parse("2025-01-01T00:00:00Z");
        List<Double> lecturas = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            lecturas.add(gen.siguiente(t0.plusSeconds(i)).cumulativeKwh());
        }
        for (int i = 1; i < lecturas.size(); i++) {
            assertTrue(lecturas.get(i) >= lecturas.get(i - 1));
        }
    }

    @Test
    void camposDentroDelRangoDelContrato() {
        GeneradorDispositivo gen = new GeneradorDispositivo("SM-0003", "T-101", 5L);
        Datagrama d = gen.siguiente(Instant.now());
        assertTrue(d.voltageRms() >= 0 && d.voltageRms() <= 400);
        assertTrue(d.activePower() >= 0);
        assertTrue(d.cumulativeKwh() >= 0);
        assertEquals(CatalogoEventos.NORMAL, d.eventCode());
        assertEquals("SM-0003", d.meterId());
        assertEquals("T-101", d.transformerId());
    }
}
