package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositorioLecturasTest {

    private static final YearMonth ENERO = YearMonth.of(2025, 1);

    private EjecutorSql sql;
    private RepositorioLecturas lecturas;

    @BeforeEach
    void baseNueva() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
        lecturas = new RepositorioLecturas(sql);
    }

    private static Datagrama lectura(String meterId, String transformerId, String instante, double kwh) {
        return Datagrama.deContrato(meterId, transformerId, Instant.parse(instante), 120.0, 0.8, kwh, "NORMAL");
    }

    private int contarLecturas() {
        return sql.consultar("SELECT count(*) FROM lectura", fila -> fila.getInt(1)).get(0);
    }

    @Test
    void insertarEsIdempotentePorMedidorYTiempo() {
        Datagrama d = lectura("SM-0001", "T-101", "2025-01-01T00:00:30Z", 4411.13);

        assertTrue(lecturas.insertar(d), "la primera vez es nueva");
        assertFalse(lecturas.insertar(d), "AC-01-2: el reenvio no crea otra fila");
        assertEquals(1, contarLecturas());
    }

    @Test
    void insertarLoteCuentaSoloLasNuevas() {
        List<Datagrama> lote = new ArrayList<>(IntStream.range(0, 1200)
                .mapToObj(i -> lectura("SM-0001", "T-101", Instant.parse("2025-01-01T00:00:00Z")
                        .plusSeconds(30L * i).toString(), 4411 + i * 0.01))
                .toList());
        lecturas.insertar(lote.get(0));   // ya estaba
        lote.add(lote.get(1));            // repetida dentro del mismo lote

        int nuevas = lecturas.insertarLote(lote);

        assertEquals(1199, nuevas);
        assertEquals(1200, contarLecturas());
    }

    @Test
    void insertarLoteVacioNoHaceNada() {
        assertEquals(0, lecturas.insertarLote(List.of()));
    }

    @Test
    void extremosDeUnTransformadorSoloMiranEseMesYEseTransformador() {
        lecturas.insertarLote(List.of(
                lectura("MACRO-T-101", "T-101", "2025-01-01T00:00:00Z", 1000.0),
                lectura("MACRO-T-101", "T-101", "2025-01-31T23:59:30Z", 1100.0),
                lectura("MACRO-T-101", "T-101", "2025-02-01T00:00:00Z", 1500.0),   // febrero: fuera
                lectura("SM-0001", "T-101", "2025-01-10T00:00:00Z", 50.0),
                lectura("SM-0001", "T-101", "2025-01-20T00:00:00Z", 40.0),          // decreciente: no importa el orden
                lectura("SM-0001", "T-101", "2025-01-15T00:00:00Z", 70.0),
                lectura("SM-0009", "T-102", "2025-01-15T00:00:00Z", 999.0)));       // otro transformador

        List<ExtremosMedidor> extremos = lecturas.extremosDelMes("T-101", ENERO);

        assertEquals(List.of(
                new ExtremosMedidor("T-101", "MACRO-T-101", true, 1000.0, 1100.0, 2),
                new ExtremosMedidor("T-101", "SM-0001", false, 40.0, 70.0, 3)), extremos);
        assertEquals(100.0, extremos.get(0).energiaKwh(), 1e-9);
    }

    @Test
    void extremosDeTodoElMesAgrupanPorTransformadorYMedidor() {
        lecturas.insertarLote(List.of(
                lectura("MACRO-T-102", "T-102", "2025-03-01T00:00:00Z", 10.0),
                lectura("MACRO-T-102", "T-102", "2025-03-02T00:00:00Z", 30.0),
                lectura("MACRO-T-101", "T-101", "2025-03-05T00:00:00Z", 5.0),
                lectura("SM-0001", "T-101", "2025-03-05T00:00:00Z", 1.0),
                lectura("SM-0001", "T-101", "2025-04-05T00:00:00Z", 9.0)));          // abril: fuera

        List<ExtremosMedidor> marzo = lecturas.extremosDelMes(YearMonth.of(2025, 3));

        assertEquals(List.of("T-101/MACRO-T-101", "T-101/SM-0001", "T-102/MACRO-T-102"),
                marzo.stream().map(e -> e.transformerId() + "/" + e.meterId()).toList());
        assertEquals(20.0, marzo.get(2).energiaKwh(), 1e-9);
    }

    @Test
    void conCalculadorBalanceReproduceElCasoT101Enero() {
        // Energias de la referencia (balance_mensual_referencia.csv, T-101, enero):
        // macro 30 582,36 kWh y medidores 29 516,12 kWh -> perdida 3,49 % (AC-02-2).
        lecturas.insertarLote(List.of(
                lectura("MACRO-T-101", "T-101", "2025-01-01T00:00:00Z", 100_000.00),
                lectura("MACRO-T-101", "T-101", "2025-01-31T23:59:30Z", 130_582.36),
                lectura("SM-0001", "T-101", "2025-01-01T00:00:00Z", 4_411.12),
                lectura("SM-0001", "T-101", "2025-01-31T23:59:30Z", 19_411.12),       // 15 000,00
                lectura("SM-0002", "T-101", "2025-01-01T00:00:00Z", 800.00),
                lectura("SM-0002", "T-101", "2025-01-31T23:59:30Z", 15_316.12)));     // 14 516,12

        List<ExtremosMedidor> extremos = lecturas.extremosDelMes("T-101", ENERO);
        Collection<Double> macro = extremos.stream().filter(ExtremosMedidor::esMacro)
                .findFirst().orElseThrow().comoLecturas();
        List<Collection<Double>> medidores = extremos.stream().filter(e -> !e.esMacro())
                .map(e -> (Collection<Double>) e.comoLecturas()).toList();

        ResultadoBalance balance = new CalculadorBalance().balance("T-101", 1, macro, medidores);

        assertEquals(30_582.36, balance.energiaMacroKwh(), 1e-6);
        assertEquals(29_516.12, balance.energiaMedidoresKwh(), 1e-6);
        assertEquals(3.49, balance.perdidaPct(), 0.05);
        assertEquals(ClaseRiesgo.NORMAL, balance.clase());
    }

    @Test
    void deTransformadorRespetaRangoOrdenYLimite() {
        lecturas.insertarLote(List.of(
                lectura("SM-0002", "T-101", "2025-01-01T00:01:00Z", 3.0),
                lectura("SM-0001", "T-101", "2025-01-01T00:00:30Z", 2.0),
                lectura("SM-0001", "T-101", "2025-01-01T00:00:00Z", 1.0),
                lectura("SM-0001", "T-101", "2025-01-02T00:00:00Z", 9.0),     // fuera del rango
                lectura("SM-0009", "T-102", "2025-01-01T00:00:30Z", 7.0)));   // otro transformador

        List<Datagrama> primeras = lecturas.deTransformador("T-101",
                Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-01-02T00:00:00Z"), 2);

        assertEquals(List.of(1.0, 2.0), primeras.stream().map(Datagrama::cumulativeKwh).toList());
        assertEquals(Instant.parse("2025-01-01T00:00:00Z"), primeras.get(0).timestamp());
        assertEquals("NORMAL", primeras.get(0).eventCode());
        assertThrows(IllegalArgumentException.class, () -> lecturas.deTransformador("T-101",
                Instant.EPOCH, Instant.now(), 0));
    }

    @Test
    void exigeUnEjecutor() {
        assertThrows(IllegalArgumentException.class, () -> new RepositorioLecturas(null));
    }
}
