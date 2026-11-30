package com.icesi.smartgrid.monolito.alarmas;

public interface ISub {

    void attach(IObs observador);

    void detach(IObs observador);

    void notifyObservers(AvisoAlarma aviso);
}
