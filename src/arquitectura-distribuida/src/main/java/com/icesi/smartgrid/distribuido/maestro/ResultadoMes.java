package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;

import java.util.List;

public record ResultadoMes(int mes, List<ResultadoBalance> transformadores, List<ResultadoBalanceCircuito> circuitos) {
}
