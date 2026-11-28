package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;

import java.util.Collection;
import java.util.List;

/**
 * {@code worker-balance} (13 §9): {@code processTask}. La logica es {@code calculador-balance}
 * (ya existe en {@code nucleo.analitica}, D-07/D-08: energia = max-min, clasifica por el
 * umbral de D-08); el worker solo adapta una {@link Tarea} a los {@link Collection} que pide
 * {@link CalculadorBalance#balance}.
 */
public class WorkerBalance {

    private final CalculadorBalance calculador = new CalculadorBalance();

    /** {@code processTask}: calcula el balance del transformador de la tarea para ese mes. */
    public ResultadoBalance procesarTarea(Tarea tarea) {
        Collection<Double> lecturasMacro = tarea.macro().comoLecturas();
        List<Collection<Double>> lecturasPorMedidor = tarea.medidores().stream()
                .map(ExtremosMedidor::comoLecturas)
                .map(lecturas -> (Collection<Double>) lecturas)
                .toList();
        return calculador.balance(tarea.transformerId(), tarea.mes(), lecturasMacro, lecturasPorMedidor);
    }

    /**
     * {@code requestTask}/{@code processTask} en bucle (13 §9: "pedir tarea, procesar, devolver
     * parcial") hasta que la cola no tenga mas trabajo pendiente ni entregado sin confirmar.
     * Si la cola no tiene nada para dar en este instante pero otro worker todavia tiene una
     * tarea en curso (que se podria reasignar, RF-29), este worker espera un poco y vuelve a
     * pedir en vez de terminar: asi un worker sano puede absorber el trabajo de uno que se
     * cayo sin que el Maestro tenga que relanzarlo. Cada resultado se entrega a
     * {@code addPartialResult} del Maestro antes de confirmar la tarea.
     *
     * @return cuantas tareas proceso este worker
     */
    public int ejecutar(ColaDeTareas cola, java.util.function.Consumer<ResultadoBalance> addPartialResult) {
        int procesadas = 0;
        while (cola.quedanTareas()) {
            ColaDeTareas.Entrega entrega = cola.obtenerTarea();
            if (entrega == null) {
                dormirBreve();
                continue;
            }
            ResultadoBalance resultado = procesarTarea(entrega.tarea());
            addPartialResult.accept(resultado);
            cola.confirmarTarea(entrega.id());
            procesadas++;
        }
        return procesadas;
    }

    private static void dormirBreve() {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
