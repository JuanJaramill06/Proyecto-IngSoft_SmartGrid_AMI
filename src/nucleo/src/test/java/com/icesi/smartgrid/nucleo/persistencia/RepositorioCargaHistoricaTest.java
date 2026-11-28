package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioCargaHistorica.Carga;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCargaHistorica.Estado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositorioCargaHistoricaTest {

    private RepositorioCargaHistorica cargas;

    @BeforeEach
    void baseNueva() {
        cargas = new RepositorioCargaHistorica(new EjecutorSql(BaseDatosPrueba.nueva()));
    }

    @Test
    void iniciarDejaLaCargaEnCursoSinFin() {
        long id = cargas.iniciar("lecturas_2025_01.csv", 1);

        Carga actual = cargas.ultima().orElseThrow();
        assertEquals(id, actual.id());
        assertEquals("lecturas_2025_01.csv", actual.archivo());
        assertEquals(1, actual.mes());
        assertEquals(Estado.EN_CURSO, actual.estado());
        assertEquals(0, actual.filasOk());
        assertNull(actual.fin());
        assertNotNull(actual.inicio());
    }

    @Test
    void completarCierraLaCargaConLosConteos() {
        long id = cargas.iniciar("lecturas_2025_02.csv", 2);

        cargas.completar(id, 1_000, 3);

        Carga actual = cargas.ultima().orElseThrow();
        assertEquals(Estado.COMPLETADA, actual.estado());
        assertEquals(1_000, actual.filasOk());
        assertEquals(3, actual.filasDescartadas());
        assertNotNull(actual.fin());
    }

    @Test
    void fallarDejaLaCargaComoFallida() {
        long id = cargas.iniciar("lecturas_2025_03.csv", null);

        cargas.fallar(id, 50, 0);

        assertEquals(Estado.FALLIDA, cargas.ultima().orElseThrow().estado());
    }

    @Test
    void ultimaEsLaMasReciente() {
        cargas.iniciar("primera.csv", 1);
        long segunda = cargas.iniciar("segunda.csv", 2);
        cargas.completar(segunda, 10, 0);

        assertEquals("segunda.csv", cargas.ultima().orElseThrow().archivo());
    }

    @Test
    void mesSoloAceptaEntreUnoYDoce() {
        assertThrows(ErrorPersistencia.class, () -> cargas.iniciar("malo.csv", 13));
        assertTrue(cargas.ultima().isEmpty());
    }

    @Test
    void exigeUnEjecutor() {
        assertThrows(IllegalArgumentException.class, () -> new RepositorioCargaHistorica(null));
    }
}
