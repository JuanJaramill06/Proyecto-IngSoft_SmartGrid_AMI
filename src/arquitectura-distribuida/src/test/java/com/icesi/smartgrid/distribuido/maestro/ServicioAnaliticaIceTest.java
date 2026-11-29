package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.distribuido.contrato.EstadoEjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.RespuestaTarea;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ServicioAnaliticaIce} contra PostgreSQL embebido (mismo patron que
 * {@link MaestroAnaliticaIntegracionTest}): el servant tal como lo invocaria un worker-balance
 * externo por ICE (sin levantar IceGrid real; eso lo cubre la prueba de integracion de 07/13 §4).
 */
class ServicioAnaliticaIceTest {

    private static final int ANIO = 2025;

    private EjecutorSql sql;
    private RepositorioLecturas lecturas;
    private RepositorioTopologia repositorioTopologia;
    private RepositorioBalance balance;

    @BeforeEach
    void baseNueva() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
        lecturas = new RepositorioLecturas(sql);
        repositorioTopologia = new RepositorioTopologia(sql);
        balance = new RepositorioBalance(sql);
    }

    private ServicioAnaliticaIce servant(long plazoReasignacionMs) {
        return new ServicioAnaliticaIce(lecturas, repositorioTopologia, balance, plazoReasignacionMs);
    }

    private void cargarUnTransformador(String transformerId, String meterId, double macroKwh, double medidorKwh) {
        sql.actualizar("INSERT INTO circuito (id, nombre, zona) VALUES ('C-1', 'Circuito 1', 'norte') "
                + "ON CONFLICT DO NOTHING");
        sql.actualizar("INSERT INTO transformador (id, nombre, circuito_id, lat, lon, zona) VALUES "
                + "('" + transformerId + "', '" + transformerId + "', 'C-1', 3.3, -76.5, 'norte')");
        sql.actualizar("INSERT INTO medidor (id, transformer_id, es_macro) VALUES "
                + "('MACRO-" + transformerId + "', '" + transformerId + "', true), "
                + "('" + meterId + "', '" + transformerId + "', false)");
        lecturas.insertarLote(List.of(
                lectura("MACRO-" + transformerId, transformerId, YearMonth.of(ANIO, 1).atDay(1), 0),
                lectura("MACRO-" + transformerId, transformerId, YearMonth.of(ANIO, 1).atEndOfMonth(), macroKwh),
                lectura(meterId, transformerId, YearMonth.of(ANIO, 1).atDay(1), 0),
                lectura(meterId, transformerId, YearMonth.of(ANIO, 1).atEndOfMonth(), medidorKwh)));
    }

    private static Datagrama lectura(String meterId, String transformerId, java.time.LocalDate dia, double kwh) {
        Instant instante = dia.atStartOfDay().toInstant(ZoneOffset.UTC);
        return Datagrama.deContrato(meterId, transformerId, instante, 120.0, 0.8, kwh, "NORMAL");
    }

    private void esperarFin(ServicioAnaliticaIce servant) throws InterruptedException {
        long limite = System.currentTimeMillis() + 10_000;
        while (servant.obtenerUltimaEjecucion(null).estado == EstadoEjecucionBalance.EnCurso) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("el balance no termino a tiempo");
            }
            Thread.sleep(20);
        }
    }

    @Test
    void sinTransformadoresTerminaCompletadaDeInmediato() throws InterruptedException {
        ServicioAnaliticaIce servant = servant(1000);

        servant.ejecutarAnio(ANIO, new int[] {1}, new String[0], null);
        esperarFin(servant);

        var fin = servant.obtenerUltimaEjecucion(null);
        assertEquals(EstadoEjecucionBalance.Completada, fin.estado);
        assertEquals(0, fin.transformadoresCalculados);
    }

    @Test
    void unTransformadorSinMacromedidorSeCuentaComoSinDatos() throws InterruptedException {
        // T-102 tiene un medidor normal pero NINGUN macromedidor ese mes: crearTareas lo omite
        // (no hay energia inyectada de referencia); antes se perdia sin avisar en ningun lado.
        sql.actualizar("INSERT INTO circuito (id, nombre, zona) VALUES ('C-1', 'Circuito 1', 'norte')");
        sql.actualizar("INSERT INTO transformador (id, nombre, circuito_id, lat, lon, zona) VALUES "
                + "('T-102', 'T102', 'C-1', 3.3, -76.5, 'norte')");
        sql.actualizar("INSERT INTO medidor (id, transformer_id, es_macro) VALUES ('SM-0002', 'T-102', false)");
        lecturas.insertarLote(List.of(
                lectura("SM-0002", "T-102", YearMonth.of(ANIO, 1).atDay(1), 0),
                lectura("SM-0002", "T-102", YearMonth.of(ANIO, 1).atEndOfMonth(), 100)));
        ServicioAnaliticaIce servant = servant(1000);

        servant.ejecutarAnio(ANIO, new int[] {1}, new String[0], null);
        esperarFin(servant);

        var fin = servant.obtenerUltimaEjecucion(null);
        assertEquals(EstadoEjecucionBalance.Completada, fin.estado);
        assertEquals(0, fin.transformadoresCalculados);
        assertEquals(1, fin.sinDatos, "T-102 se omitio por no tener macromedidor, pero se cuenta");
    }

    @Test
    void unWorkerExternoPideYConfirmaUnaTareaYQuedaPersistida() throws InterruptedException {
        cargarUnTransformador("T-101", "SM-0001", 10_000, 9_700);
        ServicioAnaliticaIce servant = servant(1000);

        servant.ejecutarAnio(ANIO, new int[] {1}, new String[0], null);

        RespuestaTarea respuesta = esperarTarea(servant);
        assertTrue(respuesta.hayTarea);
        assertEquals("T-101", respuesta.tarea.transformerId);

        Tarea tarea = ConversionAnalitica.deIce(respuesta.tarea);
        var resultado = new WorkerBalance().procesarTarea(tarea);
        servant.confirmarParcial(ConversionAnalitica.aIce(respuesta.tarea.entregaId, resultado), null);

        esperarFin(servant);
        var fin = servant.obtenerUltimaEjecucion(null);
        assertEquals(EstadoEjecucionBalance.Completada, fin.estado);
        assertEquals(1, fin.transformadoresCalculados);
        assertEquals(1, balance.transformadores(null).size());
    }

    @Test
    void unaTareaReasignadaPorLentitudNoDuplicaElResultadoSiElOriginalTerminaDespues() throws InterruptedException {
        cargarUnTransformador("T-101", "SM-0001", 10_000, 9_700);
        ServicioAnaliticaIce servant = servant(50); // plazo corto: se reasigna rapido

        servant.ejecutarAnio(ANIO, new int[] {1}, new String[0], null);

        RespuestaTarea primeraEntrega = esperarTarea(servant);
        Tarea tarea = ConversionAnalitica.deIce(primeraEntrega.tarea);
        var resultado = new WorkerBalance().procesarTarea(tarea);

        // El worker "lento" no confirma a tiempo: el maestro reasigna la misma tarea (RF-29).
        Thread.sleep(200);
        RespuestaTarea segundaEntrega = esperarTarea(servant);
        assertEquals(primeraEntrega.tarea.entregaId, segundaEntrega.tarea.entregaId, "RF-29 reusa el id");
        servant.confirmarParcial(ConversionAnalitica.aIce(segundaEntrega.tarea.entregaId, resultado), null);

        // El worker original, que no estaba caido sino lento, termina igual y confirma tarde.
        servant.confirmarParcial(ConversionAnalitica.aIce(primeraEntrega.tarea.entregaId, resultado), null);

        esperarFin(servant);
        var fin = servant.obtenerUltimaEjecucion(null);
        assertEquals(EstadoEjecucionBalance.Completada, fin.estado);
        assertEquals(1, fin.transformadoresCalculados, "no debe contar T-101 dos veces");
        assertEquals(1, balance.transformadores(null).size());
    }

    @Test
    void conFiltroDeTransformadoresSoloCalculaEsos() throws InterruptedException {
        cargarUnTransformador("T-101", "SM-0001", 10_000, 9_700);
        cargarUnTransformador("T-102", "SM-0002", 10_000, 9_700);
        ServicioAnaliticaIce servant = servant(1000);

        servant.ejecutarAnio(ANIO, new int[] {1}, new String[] {"T-101"}, null);

        RespuestaTarea respuesta = esperarTarea(servant);
        Tarea tarea = ConversionAnalitica.deIce(respuesta.tarea);
        var resultado = new WorkerBalance().procesarTarea(tarea);
        servant.confirmarParcial(ConversionAnalitica.aIce(respuesta.tarea.entregaId, resultado), null);
        esperarFin(servant);

        assertEquals(1, servant.obtenerUltimaEjecucion(null).transformadoresCalculados);
        assertEquals(1, balance.transformadores(null).size());
        assertEquals("T-101", balance.transformadores(null).get(0).transformerId());
    }

    @Test
    void siYaHayUnaEnCursoNoLanzaOtra() {
        cargarUnTransformador("T-101", "SM-0001", 10_000, 9_700);
        // Plazo largo: nadie confirma la tarea, la ejecucion se queda EN_CURSO para la prueba.
        ServicioAnaliticaIce servant = servant(60_000);

        var primera = servant.ejecutarAnio(ANIO, new int[] {1}, new String[0], null);
        var segunda = servant.ejecutarAnio(ANIO, new int[] {1}, new String[0], null);

        assertEquals(primera.numero, segunda.numero);
        assertEquals(EstadoEjecucionBalance.EnCurso, segunda.estado);
    }

    @Test
    void unMesInvalidoQuedaFallida() throws InterruptedException {
        ServicioAnaliticaIce servant = servant(1000);

        servant.ejecutarAnio(ANIO, new int[] {13}, new String[0], null);
        esperarFin(servant);

        assertEquals(EstadoEjecucionBalance.Fallida, servant.obtenerUltimaEjecucion(null).estado);
    }

    @Test
    void sinNingunaEjecucionObtenerUltimaDevuelveSinEjecucion() {
        assertEquals(EstadoEjecucionBalance.SinEjecucion, servant(1000).obtenerUltimaEjecucion(null).estado);
    }

    @Test
    void sinEjecucionEnCursoObtenerTareaNoDaMasTrabajo() {
        RespuestaTarea respuesta = servant(1000).obtenerTarea(null);

        assertFalse(respuesta.hayTarea);
        assertFalse(respuesta.masTrabajo);
    }

    private static RespuestaTarea esperarTarea(ServicioAnaliticaIce servant) throws InterruptedException {
        long limite = System.currentTimeMillis() + 5_000;
        while (true) {
            RespuestaTarea respuesta = servant.obtenerTarea(null);
            if (respuesta.hayTarea) {
                return respuesta;
            }
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("nunca hubo tarea disponible");
            }
            Thread.sleep(10);
        }
    }
}
