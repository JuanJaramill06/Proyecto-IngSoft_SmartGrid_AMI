package com.icesi.smartgrid.nucleo.dominio;

public enum ClaseRiesgo {
    NORMAL,
    ALTO_RIESGO;

    public static final double UMBRAL_ALTO_RIESGO_PCT = 10.0;

    public static ClaseRiesgo clasificar(double perdidaPct) {
        return perdidaPct > UMBRAL_ALTO_RIESGO_PCT ? ALTO_RIESGO : NORMAL;
    }
}
