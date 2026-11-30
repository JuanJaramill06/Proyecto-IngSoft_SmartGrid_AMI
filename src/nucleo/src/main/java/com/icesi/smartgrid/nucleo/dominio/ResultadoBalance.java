package com.icesi.smartgrid.nucleo.dominio;

public record ResultadoBalance(
        String transformerId,
        int mes,
        double energiaMacroKwh,
        double energiaMedidoresKwh,
        double perdidaKwh,
        double perdidaPct,
        ClaseRiesgo clase
) {

    public ResultadoBalance {
        if (transformerId == null || clase == null) {
            throw new IllegalArgumentException("transformerId y clase son obligatorios");
        }
        if (mes < 1 || mes > 12) {
            throw new IllegalArgumentException("mes debe estar entre 1 y 12: " + mes);
        }
    }
}
