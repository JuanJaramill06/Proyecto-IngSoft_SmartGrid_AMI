package com.icesi.smartgrid.nucleo.dominio;

public record ResultadoBalanceCircuito(
        String circuitoId,
        int mes,
        double energiaMacroKwh,
        double energiaMedidoresKwh,
        double perdidaKwh,
        double perdidaPct,
        ClaseRiesgo clase
) {

    public ResultadoBalanceCircuito {
        if (circuitoId == null || clase == null) {
            throw new IllegalArgumentException("circuitoId y clase son obligatorios");
        }
        if (mes < 1 || mes > 12) {
            throw new IllegalArgumentException("mes debe estar entre 1 y 12: " + mes);
        }
    }
}
