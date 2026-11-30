package com.icesi.smartgrid.servidor.alarmas;

public interface IObs {

    boolean update(AvisoAlarma aviso);

    boolean interesadoEn(String circuitoId);

    default void cerrar() {
    }
}
