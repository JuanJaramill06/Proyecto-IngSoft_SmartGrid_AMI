package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.Hallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.TipoHallazgo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaestroAnaliticaHallazgosTest {

    private ResultadoBalance balance(String transformerId, int mes, ClaseRiesgo clase, double perdidaPct) {
        return new ResultadoBalance(transformerId, mes, 1000, 900, 100, perdidaPct, clase);
    }

    private ResultadoBalanceCircuito circuito(String circuitoId, int mes, ClaseRiesgo clase, double perdidaPct) {
        return new ResultadoBalanceCircuito(circuitoId, mes, 1000, 900, 100, perdidaPct, clase);
    }

    private ResultadoMes mesConTransformador(int mes, ResultadoBalance... transformadores) {
        return new ResultadoMes(mes, List.of(transformadores), List.of());
    }

    private ResultadoMes mesConCircuito(int mes, ResultadoBalanceCircuito... circuitos) {
        return new ResultadoMes(mes, List.of(), List.of(circuitos));
    }

    @Test
    void tresMesesConsecutivosEnAltoRiesgoSonHallazgo() {
        List<ResultadoMes> meses = List.of(
                mesConTransformador(1, balance("T-101", 1, ClaseRiesgo.ALTO_RIESGO, 12)),
                mesConTransformador(2, balance("T-101", 2, ClaseRiesgo.ALTO_RIESGO, 14)),
                mesConTransformador(3, balance("T-101", 3, ClaseRiesgo.ALTO_RIESGO, 16)));

        List<Hallazgo> hallazgos = MaestroAnalitica.calcularHallazgos(meses);

        assertEquals(1, hallazgos.size());
        Hallazgo h = hallazgos.get(0);
        assertEquals(TipoHallazgo.TRANSFORMADOR, h.tipo());
        assertEquals("T-101", h.entidadId());
        assertEquals(1, h.mesInicio());
        assertEquals(3, h.mesFin());
        assertEquals(14.0, h.perdidaPctMedia(), 1e-9);
    }

    @Test
    void dosMesesConsecutivosNoBastan() {
        List<ResultadoMes> meses = List.of(
                mesConTransformador(1, balance("T-101", 1, ClaseRiesgo.ALTO_RIESGO, 12)),
                mesConTransformador(2, balance("T-101", 2, ClaseRiesgo.ALTO_RIESGO, 14)));

        assertTrue(MaestroAnalitica.calcularHallazgos(meses).isEmpty());
    }

    @Test
    void unMesNormalEnMedioCortaLaRacha() {
        List<ResultadoMes> meses = List.of(
                mesConTransformador(1, balance("T-101", 1, ClaseRiesgo.ALTO_RIESGO, 12)),
                mesConTransformador(2, balance("T-101", 2, ClaseRiesgo.NORMAL, 5)),
                mesConTransformador(3, balance("T-101", 3, ClaseRiesgo.ALTO_RIESGO, 16)),
                mesConTransformador(4, balance("T-101", 4, ClaseRiesgo.ALTO_RIESGO, 18)));

        assertTrue(MaestroAnalitica.calcularHallazgos(meses).isEmpty());
    }

    @Test
    void unHuecoDeMesesCortaLaRachaAunqueAmbosLadosSeanAltoRiesgo() {
        // mes 3 no tiene datos (p. ej. ese transformador no tuvo lectura del macro ese mes).
        List<ResultadoMes> meses = List.of(
                mesConTransformador(1, balance("T-101", 1, ClaseRiesgo.ALTO_RIESGO, 12)),
                mesConTransformador(2, balance("T-101", 2, ClaseRiesgo.ALTO_RIESGO, 14)),
                mesConTransformador(4, balance("T-101", 4, ClaseRiesgo.ALTO_RIESGO, 18)),
                mesConTransformador(5, balance("T-101", 5, ClaseRiesgo.ALTO_RIESGO, 20)));

        assertTrue(MaestroAnalitica.calcularHallazgos(meses).isEmpty());
    }

    @Test
    void unaRachaQueSigueHastaElUltimoMesSeReportaHastaAhi() {
        List<ResultadoMes> meses = List.of(
                mesConTransformador(10, balance("T-101", 10, ClaseRiesgo.ALTO_RIESGO, 12)),
                mesConTransformador(11, balance("T-101", 11, ClaseRiesgo.ALTO_RIESGO, 14)),
                mesConTransformador(12, balance("T-101", 12, ClaseRiesgo.ALTO_RIESGO, 16)));

        List<Hallazgo> hallazgos = MaestroAnalitica.calcularHallazgos(meses);

        assertEquals(1, hallazgos.size());
        assertEquals(10, hallazgos.get(0).mesInicio());
        assertEquals(12, hallazgos.get(0).mesFin());
    }

    @Test
    void detectaHallazgosDeCircuitoPorSeparadoDeLosDeTransformador() {
        List<ResultadoMes> meses = List.of(
                mesConCircuito(1, circuito("C-1", 1, ClaseRiesgo.ALTO_RIESGO, 11)),
                mesConCircuito(2, circuito("C-1", 2, ClaseRiesgo.ALTO_RIESGO, 13)),
                mesConCircuito(3, circuito("C-1", 3, ClaseRiesgo.ALTO_RIESGO, 15)));

        List<Hallazgo> hallazgos = MaestroAnalitica.calcularHallazgos(meses);

        assertEquals(1, hallazgos.size());
        assertEquals(TipoHallazgo.CIRCUITO, hallazgos.get(0).tipo());
        assertEquals("C-1", hallazgos.get(0).entidadId());
    }

    @Test
    void dosTransformadoresIndependientesPuedenTenerSuPropioHallazgo() {
        List<ResultadoMes> meses = List.of(
                mesConTransformador(1,
                        balance("T-101", 1, ClaseRiesgo.ALTO_RIESGO, 12),
                        balance("T-102", 1, ClaseRiesgo.NORMAL, 2)),
                mesConTransformador(2,
                        balance("T-101", 2, ClaseRiesgo.ALTO_RIESGO, 14),
                        balance("T-102", 2, ClaseRiesgo.NORMAL, 2)),
                mesConTransformador(3,
                        balance("T-101", 3, ClaseRiesgo.ALTO_RIESGO, 16),
                        balance("T-102", 3, ClaseRiesgo.NORMAL, 2)));

        List<Hallazgo> hallazgos = MaestroAnalitica.calcularHallazgos(meses);

        assertEquals(1, hallazgos.size());
        assertEquals("T-101", hallazgos.get(0).entidadId());
    }

    @Test
    void sinMesesNoHayHallazgos() {
        assertTrue(MaestroAnalitica.calcularHallazgos(List.of()).isEmpty());
    }
}
