package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.TipoHallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Corrida real contra PostgreSQL embebido: compara el balance distribuido (Master-Worker, 3
 * workers) con el recorrido secuencial (el mismo que hace el monolito, un transformador-mes a
 * la vez) sobre los MISMOS datos, para cerrar AC-06-2/AC-13-9 ("el resultado con 3 workers
 * coincide al 100% con el secuencial").
 */
class MaestroAnaliticaIntegracionTest {

    private static final int ANIO = 2025;

    private EjecutorSql sql;
    private RepositorioLecturas lecturas;
    private RepositorioTopologia repositorioTopologia;
    private RepositorioBalance repositorioBalance;

    @BeforeEach
    void baseNueva() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
        lecturas = new RepositorioLecturas(sql);
        repositorioTopologia = new RepositorioTopologia(sql);
        repositorioBalance = new RepositorioBalance(sql);
        cargarTopologia();
    }

    /** Dos transformadores en el mismo circuito; T-101 cae en ALTO_RIESGO 3 meses seguidos. */
    private void cargarTopologia() {
        sql.actualizar("INSERT INTO circuito (id, nombre, zona) VALUES ('C-1', 'Circuito 1', 'norte')");
        sql.actualizar("INSERT INTO transformador (id, nombre, circuito_id, lat, lon, zona) VALUES "
                + "('T-101', 'T101', 'C-1', 3.3, -76.5, 'norte'), ('T-102', 'T102', 'C-1', 3.3, -76.5, 'norte')");
        sql.actualizar("INSERT INTO medidor (id, transformer_id, es_macro) VALUES "
                + "('MACRO-T-101', 'T-101', true), ('SM-0001', 'T-101', false), "
                + "('MACRO-T-102', 'T-102', true), ('SM-0002', 'T-102', false)");
    }

    private void insertarMes(String meterId, String transformerId, int mes, double inicioKwh, double finKwh) {
        lecturas.insertarLote(List.of(
                lectura(meterId, transformerId, YearMonth.of(ANIO, mes).atDay(1).atStartOfDay().toInstant(
                        java.time.ZoneOffset.UTC), inicioKwh),
                lectura(meterId, transformerId, YearMonth.of(ANIO, mes).atEndOfMonth().atTime(23, 59, 30).toInstant(
                        java.time.ZoneOffset.UTC), finKwh)));
    }

    private static Datagrama lectura(String meterId, String transformerId, Instant instante, double kwh) {
        return Datagrama.deContrato(meterId, transformerId, instante, 120.0, 0.8, kwh, "NORMAL");
    }

    /** El mismo recorrido transformador-mes que hace el monolito (spec 06), sin distribuir. */
    private List<ResultadoBalance> calcularSecuencial(List<Integer> meses) {
        CalculadorBalance calculador = new CalculadorBalance();
        List<ResultadoBalance> resultados = new ArrayList<>();
        for (int mes : meses) {
            List<ExtremosMedidor> extremos = lecturas.extremosDelMes(YearMonth.of(ANIO, mes));
            for (Tarea tarea : MaestroAnalitica.crearTareas(mes, extremos)) {
                Collection<Double> macro = tarea.macro().comoLecturas();
                List<Collection<Double>> medidores = tarea.medidores().stream()
                        .map(ExtremosMedidor::comoLecturas)
                        .map(l -> (Collection<Double>) l)
                        .toList();
                resultados.add(calculador.balance(tarea.transformerId(), mes, macro, medidores));
            }
        }
        return resultados;
    }

    @Test
    void elResultadoDistribuidoConTresWorkersCoincideConElSecuencial() {
        // T-101: perdida alta (macro sube mucho mas que el medidor) en enero, febrero y marzo.
        insertarMes("MACRO-T-101", "T-101", 1, 0, 100_000);
        insertarMes("SM-0001", "T-101", 1, 0, 5_000);
        insertarMes("MACRO-T-101", "T-101", 2, 100_000, 200_000);
        insertarMes("SM-0001", "T-101", 2, 5_000, 10_000);
        insertarMes("MACRO-T-101", "T-101", 3, 200_000, 300_000);
        insertarMes("SM-0001", "T-101", 3, 10_000, 15_000);
        // T-102: perdida normal todo el periodo.
        insertarMes("MACRO-T-102", "T-102", 1, 0, 10_000);
        insertarMes("SM-0002", "T-102", 1, 0, 9_700);
        insertarMes("MACRO-T-102", "T-102", 2, 10_000, 20_000);
        insertarMes("SM-0002", "T-102", 2, 9_700, 19_400);
        insertarMes("MACRO-T-102", "T-102", 3, 20_000, 30_000);
        insertarMes("SM-0002", "T-102", 3, 19_400, 29_100);

        List<Integer> meses = List.of(1, 2, 3);
        List<ResultadoBalance> secuencial = calcularSecuencial(meses);

        TopologiaEnMemoria topologia = repositorioTopologia.cargar();
        ResultadoAnio distribuido = MaestroAnalitica.ejecutarAnio(ANIO, meses, lecturas, 3, topologia, 200);
        List<ResultadoBalance> transformadoresDistribuido = distribuido.meses().stream()
                .flatMap(m -> m.transformadores().stream())
                .toList();

        // AC-06-2/AC-13-9: mismo numero de filas y, orden aparte, los mismos valores exactos.
        assertEquals(secuencial.size(), transformadoresDistribuido.size());
        assertEquals(ordenarComoTexto(secuencial), ordenarComoTexto(transformadoresDistribuido));

        // T-101 estuvo en ALTO_RIESGO los 3 meses: D-13 lo marca como hallazgo continuo.
        assertTrue(distribuido.hallazgos().stream()
                .anyMatch(h -> h.tipo() == TipoHallazgo.TRANSFORMADOR && h.entidadId().equals("T-101")));
        assertFalse(distribuido.hallazgos().stream()
                .anyMatch(h -> h.entidadId().equals("T-102")));

        // El circuito C-1 consolida ambos transformadores cada mes.
        assertEquals(3, distribuido.meses().stream().mapToLong(m -> m.circuitos().size()).sum());
    }

    @Test
    void ejecutarAnioConFiltroDeTransformadoresSoloCalculaEsos() {
        insertarMes("MACRO-T-101", "T-101", 1, 0, 10_000);
        insertarMes("SM-0001", "T-101", 1, 0, 9_700);
        insertarMes("MACRO-T-102", "T-102", 1, 0, 10_000);
        insertarMes("SM-0002", "T-102", 1, 0, 9_700);

        TopologiaEnMemoria topologia = repositorioTopologia.cargar();
        ResultadoAnio resultado = MaestroAnalitica.ejecutarAnio(
                ANIO, List.of(1), lecturas, 2, topologia, 200, java.util.Set.of("T-101"));

        List<ResultadoBalance> transformadores = resultado.meses().get(0).transformadores();
        assertEquals(1, transformadores.size());
        assertEquals("T-101", transformadores.get(0).transformerId());
    }

    @Test
    void persistirDejaLosResultadosConsultablesDesdeElRepositorio() {
        insertarMes("MACRO-T-101", "T-101", 1, 0, 10_000);
        insertarMes("SM-0001", "T-101", 1, 0, 9_700);
        insertarMes("MACRO-T-102", "T-102", 1, 0, 10_000);
        insertarMes("SM-0002", "T-102", 1, 0, 9_700);

        TopologiaEnMemoria topologia = repositorioTopologia.cargar();
        ResultadoAnio resultado = MaestroAnalitica.ejecutarAnio(ANIO, List.of(1), lecturas, 2, topologia, 200);

        MaestroAnalitica.persistir(resultado, repositorioBalance);

        assertEquals(2, repositorioBalance.transformadores(null).size());
        assertEquals(1, repositorioBalance.circuitos().size());
        for (ResultadoBalance r : repositorioBalance.transformadores(null)) {
            assertEquals(ClaseRiesgo.NORMAL, r.clase());
        }
    }

    private static List<String> ordenarComoTexto(List<ResultadoBalance> resultados) {
        return resultados.stream()
                .map(r -> r.transformerId() + "|" + r.mes() + "|" + r.energiaMacroKwh() + "|"
                        + r.energiaMedidoresKwh() + "|" + r.perdidaPct() + "|" + r.clase())
                .sorted()
                .collect(Collectors.toList());
    }
}
