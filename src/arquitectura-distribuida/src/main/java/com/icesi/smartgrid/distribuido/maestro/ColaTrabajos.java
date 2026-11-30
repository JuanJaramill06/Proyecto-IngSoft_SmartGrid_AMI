package com.icesi.smartgrid.distribuido.maestro;

public interface ColaTrabajos {

    record Entrega(long id, Tarea tarea) {
    }

    Entrega obtenerTarea();

    void confirmarTarea(long id);

    int reasignarVencidas();

    boolean quedanTareas();
}
