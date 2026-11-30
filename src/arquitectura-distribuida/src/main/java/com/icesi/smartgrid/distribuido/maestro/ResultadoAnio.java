package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.Hallazgo;

import java.util.List;

public record ResultadoAnio(List<ResultadoMes> meses, List<Hallazgo> hallazgos) {
}
