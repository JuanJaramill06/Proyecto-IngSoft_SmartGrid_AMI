package com.icesi.smartgrid.distribuido.maestro;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

public class ColaTrabajosEnMemoria implements ColaTrabajos {

    private record EnCurso(Entrega entrega, long vencimientoNanos) {
    }

    private final Queue<Entrega> pendientes = new ArrayDeque<>();
    private final Map<Long, EnCurso> enCurso = new HashMap<>();
    private long contador;
    private final long plazoReasignacionNanos;

    public ColaTrabajosEnMemoria(List<Tarea> tareas, long plazoReasignacionMs) {
        if (plazoReasignacionMs <= 0) {
            throw new IllegalArgumentException("plazoReasignacionMs debe ser mayor que 0");
        }
        for (Tarea tarea : tareas) {
            pendientes.add(new Entrega(++contador, tarea));
        }
        this.plazoReasignacionNanos = plazoReasignacionMs * 1_000_000L;
    }

    @Override
    public synchronized Entrega obtenerTarea() {
        Entrega entrega = pendientes.poll();
        if (entrega == null) {
            return null;
        }
        enCurso.put(entrega.id(), new EnCurso(entrega, System.nanoTime() + plazoReasignacionNanos));
        return entrega;
    }

    @Override
    public synchronized void confirmarTarea(long id) {
        enCurso.remove(id);
        pendientes.removeIf(entrega -> entrega.id() == id);
    }

    @Override
    public synchronized int reasignarVencidas() {
        long ahora = System.nanoTime();
        int reasignadas = 0;
        for (var iterador = enCurso.entrySet().iterator(); iterador.hasNext();) {
            Map.Entry<Long, EnCurso> entrada = iterador.next();
            if (entrada.getValue().vencimientoNanos() <= ahora) {
                iterador.remove();
                pendientes.add(entrada.getValue().entrega());
                reasignadas++;
            }
        }
        return reasignadas;
    }

    @Override
    public synchronized boolean quedanTareas() {
        return !pendientes.isEmpty() || !enCurso.isEmpty();
    }
}
