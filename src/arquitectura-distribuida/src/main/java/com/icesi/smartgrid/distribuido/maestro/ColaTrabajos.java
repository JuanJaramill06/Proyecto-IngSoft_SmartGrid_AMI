package com.icesi.smartgrid.distribuido.maestro;

/**
 * Interfaz del componente {@code cola-trabajos-balance} del Deployment.pdf (interfaz provista
 * {@code ColaTrabajos}): el {@code getTask()}/{@code processTask()} de {@code maestro-analitica}
 * (13 §9). {@link ColaTrabajosEnMemoria} es hoy la unica implementacion.
 */
public interface ColaTrabajos {

    record Entrega(long id, Tarea tarea) {
    }

    /** {@code requestTask()}: la siguiente tarea pendiente, o {@code null} si no hay. */
    Entrega obtenerTarea();

    /** El worker termino {@code processTask} y devolvio el resultado: libera la entrega. */
    void confirmarTarea(long id);

    /** RF-29: reencola las entregas cuyo plazo vencio sin confirmacion. @return cuantas. */
    int reasignarVencidas();

    /** Falta trabajo mientras haya tareas pendientes o entregadas sin confirmar. */
    boolean quedanTareas();
}
