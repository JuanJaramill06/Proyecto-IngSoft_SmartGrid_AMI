package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.Hallazgo;

import java.util.List;

/** RF-24/D-13: el balance de los meses corridos y los hallazgos de fuga/hurto continuo. */
public record ResultadoAnio(List<ResultadoMes> meses, List<Hallazgo> hallazgos) {
}
