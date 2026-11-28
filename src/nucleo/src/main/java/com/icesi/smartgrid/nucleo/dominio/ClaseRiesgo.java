package com.icesi.smartgrid.nucleo.dominio;

/**
 * Clasificacion de riesgo por perdida de energia (docs/decisiones.md D-08: umbral 10%).
 */
public enum ClaseRiesgo {
    NORMAL,
    ALTO_RIESGO;

    public static final double UMBRAL_ALTO_RIESGO_PCT = 10.0;

    /** D-08/06-analitica: ALTO_RIESGO si la perdida porcentual supera (estrictamente) el 10%. */
    public static ClaseRiesgo clasificar(double perdidaPct) {
        return perdidaPct > UMBRAL_ALTO_RIESGO_PCT ? ALTO_RIESGO : NORMAL;
    }
}
