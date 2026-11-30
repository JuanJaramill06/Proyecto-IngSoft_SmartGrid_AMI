package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;

import java.util.Collection;
import java.util.List;

public class WorkerBalance {

    private final CalculadorBalance calculador = new CalculadorBalance();

    public ResultadoBalance procesarTarea(Tarea tarea) {
        Collection<Double> lecturasMacro = tarea.macro().comoLecturas();
        List<Collection<Double>> lecturasPorMedidor = tarea.medidores().stream()
                .map(ExtremosMedidor::comoLecturas)
                .map(lecturas -> (Collection<Double>) lecturas)
                .toList();
        return calculador.balance(tarea.transformerId(), tarea.mes(), lecturasMacro, lecturasPorMedidor);
    }

    public int ejecutar(ColaTrabajos cola, java.util.function.Consumer<ResultadoBalance> addPartialResult) {
        int procesadas = 0;
        while (cola.quedanTareas()) {
            ColaTrabajos.Entrega entrega = cola.obtenerTarea();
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
