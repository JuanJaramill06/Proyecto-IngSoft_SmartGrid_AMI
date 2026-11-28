package com.icesi.smartgrid.nucleo.dominio;

/**
 * Balance mensual de un transformador (docs/specs/03-base-de-datos.md, tabla
 * {@code balance_mensual}; docs/specs/06-analitica.md). Lo arma {@code CalculadorBalance}
 * (paquete {@code analitica}); este record solo guarda el resultado ya calculado.
 */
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
