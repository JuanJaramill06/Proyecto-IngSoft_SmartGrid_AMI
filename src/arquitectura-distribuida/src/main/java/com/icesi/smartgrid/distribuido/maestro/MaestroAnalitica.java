package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
}
