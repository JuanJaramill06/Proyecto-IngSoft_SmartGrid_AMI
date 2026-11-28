package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * {@code maestro-analitica} (13 §9): createTasks/getTask/addPartialResult/processPartialResult.
 * Este commit trae {@code createTasks}; el resto llega en los commits siguientes junto con
 * {@code worker-balance}.
 *
 * <p>Las fuentes de datos ({@code cargador-listado-red} = {@code RepositorioTopologia},
 * {@code lector-historico} = {@code RepositorioLecturas}) ya existen en {@code nucleo}
 * (propiedad de B); el Maestro solo las consume, no las reimplementa.</p>
 */
public final class MaestroAnalitica {

    private MaestroAnalitica() {
    }

    /**
     * RF-28: una tarea autocontenida por transformador, con su macro y sus medidores de ese
     * mes. Un transformador sin lectura de su macromedidor en el mes no tiene como calcularse
     * (no hay energia inyectada de referencia) y se omite: {@code processPartialResult} lo
     * reporta aparte en vez de fallar toda la corrida.
     */
    public static List<Tarea> crearTareas(int mes, List<ExtremosMedidor> extremosDelMes) {
        Map<String, List<ExtremosMedidor>> porTransformador = new LinkedHashMap<>();
        for (ExtremosMedidor extremo : extremosDelMes) {
            porTransformador.computeIfAbsent(extremo.transformerId(), id -> new ArrayList<>()).add(extremo);
        }

        List<Tarea> tareas = new ArrayList<>();
        for (Map.Entry<String, List<ExtremosMedidor>> entrada : porTransformador.entrySet()) {
            ExtremosMedidor macro = null;
            List<ExtremosMedidor> medidores = new ArrayList<>();
            for (ExtremosMedidor extremo : entrada.getValue()) {
                if (extremo.esMacro()) {
                    macro = extremo;
                } else {
                    medidores.add(extremo);
                }
            }
            if (macro != null) {
                tareas.add(new Tarea(entrada.getKey(), mes, macro, medidores));
            }
        }
        return tareas;
    }

    /**
     * {@code getTask}/{@code addPartialResult}/{@code processPartialResult} (13 §9): lanza
     * {@code numWorkers} hilos de {@code worker-balance} contra una {@link ColaDeTareas}
     * compartida, espera a que se procesen todas (reasignando las que un worker no confirme,
     * RF-29) y consolida por circuito ({@code consolidador-circuitos}, el <i>reduce</i> que la
     * dependencia cruzada entre transformadores de un mismo circuito saca de los workers).
     *
     * @param plazoReasignacionMs cuanto espera una tarea entregada sin confirmar antes de
     *                            volver a la cola (RF-29); corto en pruebas, mas holgado en
     *                            produccion
     */
    public static ResultadoMes ejecutarMes(int mes, List<Tarea> tareas, int numWorkers,
                                            TopologiaEnMemoria topologia, long plazoReasignacionMs) {
        ColaDeTareas cola = new ColaDeTareas(tareas, plazoReasignacionMs);
        List<ResultadoBalance> resultados = ejecutarConCola(cola, numWorkers);
        return new ResultadoMes(mes, resultados, consolidarPorCircuito(mes, resultados, topologia));
    }

    /**
     * La parte de {@code ejecutarMes} que lanza los workers contra una cola ya construida, sin
     * consolidar por circuito. Separado para que las pruebas de RF-29/AC-07-3 puedan preparar
     * la {@link ColaDeTareas} a mano (por ejemplo, tomar una entrega y no confirmarla, como si
     * ese worker se hubiera caido) antes de lanzar la corrida real.
     */
    static List<ResultadoBalance> ejecutarConCola(ColaDeTareas cola, int numWorkers) {
        if (numWorkers <= 0) {
            throw new IllegalArgumentException("numWorkers debe ser mayor que 0");
        }
        List<ResultadoBalance> resultados = new CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(numWorkers);
        List<Future<?>> workers = new ArrayList<>();
        for (int i = 0; i < numWorkers; i++) {
            workers.add(pool.submit(() -> new WorkerBalance().ejecutar(cola, resultados::add)));
        }

        // El Maestro vigila mientras falte trabajo: reasigna lo que vencio sin confirmar
        // (RF-29) hasta que la cola quede vacia; los workers vivos siguen pidiendo tarea.
        while (cola.quedanTareas()) {
            cola.reasignarVencidas();
            dormirBreve();
        }
        esperar(workers);
        pool.shutdown();
        return List.copyOf(resultados);
    }

    /** {@code consolidador-circuitos}: agrupa los resultados por transformador en su circuito. */
    private static List<ResultadoBalanceCircuito> consolidarPorCircuito(int mes, List<ResultadoBalance> resultados,
                                                                          TopologiaEnMemoria topologia) {
        Map<String, List<ResultadoBalance>> porCircuito = new LinkedHashMap<>();
        for (ResultadoBalance resultado : resultados) {
            topologia.circuitoDelTransformador(resultado.transformerId())
                    .ifPresent(circuitoId -> porCircuito.computeIfAbsent(circuitoId, id -> new ArrayList<>())
                            .add(resultado));
        }
        CalculadorBalance calculador = new CalculadorBalance();
        List<ResultadoBalanceCircuito> circuitos = new ArrayList<>();
        for (Map.Entry<String, List<ResultadoBalance>> entrada : porCircuito.entrySet()) {
            circuitos.add(calculador.consolidarCircuito(entrada.getKey(), mes, entrada.getValue()));
        }
        return circuitos;
    }

    private static void esperar(List<Future<?>> workers) {
        for (Future<?> worker : workers) {
            try {
                worker.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                throw new RuntimeException("fallo un worker-balance", e.getCause());
            }
        }
    }

    private static void dormirBreve() {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
