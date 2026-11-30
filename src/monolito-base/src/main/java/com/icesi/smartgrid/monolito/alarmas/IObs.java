package com.icesi.smartgrid.monolito.alarmas;

public interface IObs {

    boolean update(AvisoAlarma aviso);

    boolean interesadoEn(String circuitoId);

    default void cerrar() {
    }
}
