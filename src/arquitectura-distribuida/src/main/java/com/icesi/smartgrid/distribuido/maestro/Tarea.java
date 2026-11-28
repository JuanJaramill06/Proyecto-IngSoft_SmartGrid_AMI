package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;

import java.util.List;

/**
 * Tarea autocontenida del balance anual por (transformador, mes) (RF-28, 13 §9, "Separable
 * Dependencies"): trae una copia de solo lectura de los extremos del macromedidor y de cada
 * medidor de ese transformador en ese mes, asi {@code worker-balance} la procesa sin volver a
 * consultar la base de datos ni compartir estado con otras tareas.
 */
public record Tarea(String transformerId, int mes, ExtremosMedidor macro, List<ExtremosMedidor> medidores) {

    public Tarea {
        if (transformerId == null || macro == null) {
            throw new IllegalArgumentException("transformerId y macro son obligatorios");
        }
        if (!macro.esMacro()) {
            throw new IllegalArgumentException("macro debe ser el macromedidor del transformador");
        }
        medidores = List.copyOf(medidores == null ? List.of() : medidores);
    }
}
