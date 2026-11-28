package com.icesi.smartgrid.distribuido.maestro;

import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * El {@code getTask()} de {@code maestro-analitica} (13 §9): cada worker pide la siguiente
 * tarea cuando termina la anterior (mismo efecto que {@code prefetch=1}), en vez de recibirlas
 * empujadas. Hoy es una cola en memoria (sin la capa ICE todavia, ver la nota del pom); cuando
 * exista el adapter ICE de B, {@code obtenerTarea}/{@code confirmarTarea} son exactamente los
 * metodos que ese adapter expone por invocacion remota.
 *
 * <p>RF-29: si un worker no confirma una tarea dentro del plazo (se cayo o quedo colgado), el
 * Maestro la reasigna a quien la pida despues. La deteccion es explicita
 * ({@link #reasignarVencidas()}), no un hilo de fondo, para que la orquestacion (commit 3) y
 * las pruebas controlen cuando se revisa.</p>
 */
public class ColaDeTareas {

    public record Entrega(long id, Tarea tarea) {
    }

    private record EnCurso(Entrega entrega, long vencimientoNanos) {
    }

    private final BlockingQueue<Entrega> pendientes = new LinkedBlockingQueue<>();
    private final Map<Long, EnCurso> enCurso = new ConcurrentHashMap<>();
    private final AtomicLong contador = new AtomicLong();
    private final long plazoReasignacionNanos;

    public ColaDeTareas(List<Tarea> tareas, long plazoReasignacionMs) {
        if (plazoReasignacionMs <= 0) {
            throw new IllegalArgumentException("plazoReasignacionMs debe ser mayor que 0");
        }
        for (Tarea tarea : tareas) {
            pendientes.add(new Entrega(contador.incrementAndGet(), tarea));
        }
        this.plazoReasignacionNanos = plazoReasignacionMs * 1_000_000L;
    }

    /** {@code requestTask()}: la siguiente tarea pendiente, o {@code null} si no hay. */
    public Entrega obtenerTarea() {
        Entrega entrega = pendientes.poll();
        if (entrega == null) {
            return null;
        }
        enCurso.put(entrega.id(), new EnCurso(entrega, System.nanoTime() + plazoReasignacionNanos));
        return entrega;
    }

    /** El worker termino {@code processTask} y devolvio el resultado: libera la entrega. */
    public void confirmarTarea(long id) {
        enCurso.remove(id);
    }

    /** RF-29: reencola las entregas cuyo plazo vencio sin confirmacion. @return cuantas. */
    public int reasignarVencidas() {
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

    /** Falta trabajo mientras haya tareas pendientes o entregadas sin confirmar. */
    public boolean quedanTareas() {
        return !pendientes.isEmpty() || !enCurso.isEmpty();
    }
}
