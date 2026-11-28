package com.icesi.smartgrid.nucleo.analitica;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalculadorBalanceTest {

    private final CalculadorBalance calculador = new CalculadorBalance();

    // --- energiaMensual / energiaInyectada ---

    @Test
    void energiaMensualEsMaximoMenosMinimo() {
        assertEquals(1000.0, calculador.energiaMensual(List.of(10_000.0, 10_500.0, 11_000.0)), 1e-9);
    }

    @Test
    void energiaMensualNoDependeDelOrdenDeLasLecturas() {
        assertEquals(1000.0, calculador.energiaMensual(List.of(11_000.0, 10_000.0, 10_500.0)), 1e-9);
    }

    @Test
    void energiaMensualConUnaSolaLecturaEsCero() {
        assertEquals(0.0, calculador.energiaMensual(List.of(10_000.0)), 1e-9);
    }

    @Test
    void energiaMensualSinLecturasLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class, () -> calculador.energiaMensual(List.of()));
        assertThrows(IllegalArgumentException.class, () -> calculador.energiaMensual(null));
    }

    @Test
    void energiaInyectadaDelegaEnEnergiaMensual() {
        assertEquals(1000.0, calculador.energiaInyectada(List.of(10_000.0, 11_000.0)), 1e-9);
    }

    // --- energiaConsumida ---

    @Test
    void energiaConsumidaSumaLaEnergiaDeCadaMedidor() {
        double total = calculador.energiaConsumida(List.of(
                List.of(5_000.0, 5_500.0),   // 500.0
                List.of(3_000.0, 3_465.1)    // 465.1
        ));
        assertEquals(965.1, total, 1e-9);
    }

    @Test
    void energiaConsumidaSinMedidoresEsCero() {
        assertEquals(0.0, calculador.energiaConsumida(List.of()), 1e-9);
    }

    // --- balance ---

    /** AC-02-2: con el caso T-101/enero el balance da perdida 3,49 % (+-0,05). */
    @Test
    void balanceT101EneroDaPerdida349Porciento() {
        ResultadoBalance resultado = calculador.balance("T-101", 1,
                List.of(10_000.0, 11_000.0),
                List.of(
                        List.of(5_000.0, 5_500.0),
                        List.of(3_000.0, 3_465.1)
                ));

        assertEquals("T-101", resultado.transformerId());
        assertEquals(1, resultado.mes());
        assertEquals(1000.0, resultado.energiaMacroKwh(), 1e-9);
        assertEquals(965.1, resultado.energiaMedidoresKwh(), 1e-9);
        assertEquals(34.9, resultado.perdidaKwh(), 1e-9);
        assertEquals(3.49, resultado.perdidaPct(), 0.05);
        assertEquals(ClaseRiesgo.NORMAL, resultado.clase());
    }

    @Test
    void balanceConPerdidaSobreElDiezPorcientoEsAltoRiesgo() {
        ResultadoBalance resultado = calculador.balance("T-102", 2,
                List.of(10_000.0, 11_000.0),
                List.of(List.of(5_000.0, 5_300.0)));

        assertEquals(700.0, resultado.perdidaKwh(), 1e-9);
        assertEquals(70.0, resultado.perdidaPct(), 1e-9);
        assertEquals(ClaseRiesgo.ALTO_RIESGO, resultado.clase());
    }

    @Test
    void balanceConMacroEnCeroNoDividePorCero() {
        ResultadoBalance resultado = calculador.balance("T-103", 3,
                List.of(10_000.0, 10_000.0),
                List.of(List.of(5_000.0, 5_000.0)));

        assertEquals(0.0, resultado.energiaMacroKwh(), 1e-9);
        assertEquals(0.0, resultado.perdidaPct(), 1e-9);
        assertEquals(ClaseRiesgo.NORMAL, resultado.clase());
    }

    // --- consolidarCircuito ---

    @Test
    void consolidarCircuitoSumaSusTransformadores() {
        ResultadoBalance t101 = calculador.balance("T-101", 1,
                List.of(10_000.0, 11_000.0),
                List.of(List.of(5_000.0, 5_500.0), List.of(3_000.0, 3_465.1)));
        ResultadoBalance t102 = calculador.balance("T-102", 1,
                List.of(20_000.0, 20_500.0),
                List.of(List.of(10_000.0, 10_470.0)));

        ResultadoBalanceCircuito circuito = calculador.consolidarCircuito("C-01", 1, List.of(t101, t102));

        assertEquals("C-01", circuito.circuitoId());
        assertEquals(1, circuito.mes());
        assertEquals(1500.0, circuito.energiaMacroKwh(), 1e-9);
        assertEquals(965.1 + 470.0, circuito.energiaMedidoresKwh(), 1e-9);
    }

    @Test
    void consolidarCircuitoConMesesDistintosLanzaExcepcion() {
        ResultadoBalance enero = calculador.balance("T-101", 1, List.of(10_000.0, 11_000.0), List.of(List.of(5_000.0, 5_900.0)));
        ResultadoBalance febrero = calculador.balance("T-102", 2, List.of(10_000.0, 11_000.0), List.of(List.of(5_000.0, 5_900.0)));

        assertThrows(IllegalArgumentException.class,
                () -> calculador.consolidarCircuito("C-01", 1, List.of(enero, febrero)));
    }

    @Test
    void consolidarCircuitoSinResultadosLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class, () -> calculador.consolidarCircuito("C-01", 1, List.of()));
    }

    // --- esCriticoContinuo (D-13) ---

    @Test
    void tresMesesConsecutivosEnAltoRiesgoEsCriticoContinuo() {
        assertTrue(calculador.esCriticoContinuo(List.of(
                ClaseRiesgo.NORMAL, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.NORMAL)));
    }

    @Test
    void soloDosMesesConsecutivosNoEsCriticoContinuo() {
        assertFalse(calculador.esCriticoContinuo(List.of(
                ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.NORMAL, ClaseRiesgo.ALTO_RIESGO)));
    }

    @Test
    void mesesAltoRiesgoNoConsecutivosNoEsCriticoContinuo() {
        assertFalse(calculador.esCriticoContinuo(List.of(
                ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.NORMAL, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.NORMAL, ClaseRiesgo.ALTO_RIESGO)));
    }

    @Test
    void listaVaciaNoEsCriticoContinuo() {
        assertFalse(calculador.esCriticoContinuo(List.of()));
    }

    @Test
    void laRachaPuedeTerminarAlFinalDeLaLista() {
        assertTrue(calculador.esCriticoContinuo(List.of(
                ClaseRiesgo.NORMAL, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.ALTO_RIESGO, ClaseRiesgo.ALTO_RIESGO)));
    }
}
