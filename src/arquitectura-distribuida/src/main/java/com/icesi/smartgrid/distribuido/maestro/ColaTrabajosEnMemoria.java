package com.icesi.smartgrid.distribuido.maestro;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/**
 * Implementacion en memoria de {@link ColaTrabajos}: cada worker pide la siguiente tarea cuando
 * termina la anterior (mismo efecto que {@code prefetch=1}), en vez de recibirlas empujadas.
 * Hoy vive en el mismo proceso que {@code maestro-analitica}; cuando el adapter ICE expone
 * {@code obtenerTarea}/{@code confirmarTarea} a workers externos, son exactamente estos metodos
 * los que invoca por invocacion remota.
 *
 * <p>Todos los metodos son {@code synchronized} sobre el mismo monitor: mover una entrega de
 * {@code pendientes} a {@code enCurso} (en {@link #obtenerTarea()}) debe ser atomico respecto a
 * {@link #quedanTareas()}, que un hilo distinto (el que orquesta el mes en
 * {@code ServicioAnaliticaIce}) puede estar consultando en ese mismo instante: sin el lock, hay
 * una ventana entre sacar de pendientes y meter en enCurso donde ambas colecciones se ven vacias
 * y ese hilo concluiria el mes antes de que la tarea se confirme.</p>
 *
 * <p>RF-29: si un worker no confirma una tarea dentro del plazo (se cayo o quedo colgado), el
 * Maestro la reasigna a quien la pida despues. La deteccion es explicita
 * ({@link #reasignarVencidas()}), no un hilo de fondo, para que la orquestacion y las pruebas
 * controlen cuando se revisa.</p>
 */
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
        // Confirmacion tardia (RF-29): si la tarea ya vencio y volvio a la cola, su resultado
        // igual es valido; se saca de pendientes para no rehacerla ni dejar el mes esperando.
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
