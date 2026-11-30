package com.icesi.smartgrid.nucleo.dominio;

public interface Topologia {

    boolean existeTransformador(String transformerId);

    default boolean medidorPerteneceATransformador(String meterId, String transformerId) {
        return true;
    }
}
