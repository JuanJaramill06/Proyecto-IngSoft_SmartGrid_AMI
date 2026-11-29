package com.icesi.smartgrid.servidor.alarmas;

/**
 * Observer (Sesion 26), participante {@code ISub}: lo que ofrece el sujeto observado.
 * Docs/specs/13-patrones-implementacion.md §2.
 */
public interface ISub {

    void attach(IObs observador);

    void detach(IObs observador);

    void notifyObservers(AvisoAlarma aviso);
}
