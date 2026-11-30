package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;

import java.util.List;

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
