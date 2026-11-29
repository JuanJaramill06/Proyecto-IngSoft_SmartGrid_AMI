package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.distribuido.contrato.EjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.EstadoEjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.ResultadoParcialBalance;
import com.icesi.smartgrid.distribuido.contrato.RespuestaTarea;
import com.icesi.smartgrid.distribuido.contrato.ServicioAnalitica;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import com.zeroc.Ice.Current;

import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Servant ICE de {@code maestro-analitica} (13 §4/§9, RF-28/RF-29): el {@code Server} del patron
 * Broker; {@link ServicioAnalitica} (generado del Slice) es su Server-Side Proxy. Workers
 * externos (otros procesos, localizados hacia aca por IceGrid) piden tarea y confirman
 * parciales por invocacion ICE; {@code servidor-aplicacion} dispara la corrida y consulta su
 * estado por el mismo proxy.
 *
 * <p>Por cada mes crea una {@link ColaTrabajosEnMemoria} (el componente {@code cola-trabajos-balance}
 * del Deployment.pdf) y espera a que se vacie reasignando lo vencido (RF-29), exactamente como
 * {@code MaestroAnalitica.ejecutarConCola} pero sin lanzar hilos locales: el trabajo lo hacen los
 * worker-balance externos que llaman {@link #obtenerTarea}/{@link #confirmarParcial}.</p>
 */
public final class ServicioAnaliticaIce implements ServicioAnalitica {

    private static final System.Logger LOG = System.getLogger(ServicioAnaliticaIce.class.getName());

    public static final String IDENTIDAD = "maestro-analitica";

    // La clave es "transformerId|mes": si una tarea se reasigna por lentitud (no por caida
    // real, RF-29) y el worker original termina igual, su resultado tardio reemplaza al del
    // worker que la reproceso en vez de sumarse (evita contar el transformador dos veces).
    private record MesEnCurso(ColaTrabajos cola, Map<String, ResultadoBalance> parciales) {
    }

    private static final class Ejecucion {
        final long numero;
        final Instant inicio = Instant.now();
        volatile Instant fin;
        volatile EstadoEjecucionBalance estado = EstadoEjecucionBalance.EnCurso;
        final AtomicReference<MesEnCurso> mesActual = new AtomicReference<>();
        volatile long duracionMs;
        volatile long cpuMs;
        volatile long memoriaPicoMb;
        volatile int transformadoresCalculados;
        volatile int circuitosCalculados;
        volatile int sinDatos;
        volatile int hallazgosCount;
        volatile String error;

        Ejecucion(long numero) {
            this.numero = numero;
        }
    }

    private final RepositorioLecturas lecturas;
    private final RepositorioTopologia repositorioTopologia;
    private final RepositorioBalance balance;
    private final long plazoReasignacionMs;
    private final ExecutorService hilo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "maestro-analitica");
        t.setDaemon(true);
        return t;
    });

    private final AtomicReference<Ejecucion> ejecucionActual = new AtomicReference<>();
    private long contador;

    public ServicioAnaliticaIce(RepositorioLecturas lecturas, RepositorioTopologia repositorioTopologia,
                                 RepositorioBalance balance, long plazoReasignacionMs) {
        this.lecturas = lecturas;
        this.repositorioTopologia = repositorioTopologia;
        this.balance = balance;
        this.plazoReasignacionMs = plazoReasignacionMs;
    }

    @Override
    public synchronized EjecucionBalance ejecutarAnio(int anio, int[] mesesArr, String[] filtroArr, Current current) {
        Ejecucion previa = ejecucionActual.get();
        if (previa != null && previa.estado == EstadoEjecucionBalance.EnCurso) {
            return aIce(previa);
        }
        Ejecucion nueva = new Ejecucion(++contador);
        ejecucionActual.set(nueva);

        List<Integer> meses = new ArrayList<>();
        for (int mes : mesesArr) {
            meses.add(mes);
        }
        if (meses.isEmpty()) {
            meses = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
        }
        Set<String> filtro = Set.of(filtroArr);
        List<Integer> mesesFinal = meses;
        hilo.submit(() -> ejecutar(nueva, anio, mesesFinal, filtro));
        return aIce(nueva);
    }

    @Override
    public EjecucionBalance obtenerUltimaEjecucion(Current current) {
        Ejecucion actual = ejecucionActual.get();
        return actual == null ? sinEjecucion() : aIce(actual);
    }

    @Override
    public RespuestaTarea obtenerTarea(Current current) {
        Ejecucion actual = ejecucionActual.get();
        if (actual == null || actual.estado != EstadoEjecucionBalance.EnCurso) {
            return new RespuestaTarea(false, false, null);
        }
        MesEnCurso mes = actual.mesActual.get();
        if (mes == null) {
            return new RespuestaTarea(false, true, null);
        }
        ColaTrabajos.Entrega entrega = mes.cola().obtenerTarea();
        if (entrega == null) {
            return new RespuestaTarea(false, true, null);
        }
        return new RespuestaTarea(true, true, ConversionAnalitica.aIce(entrega));
    }

    @Override
    public void confirmarParcial(ResultadoParcialBalance resultado, Current current) {
        Ejecucion actual = ejecucionActual.get();
        if (actual == null) {
            return;
        }
        MesEnCurso mes = actual.mesActual.get();
        if (mes == null) {
            return;
        }
        // El resultado se agrega ANTES de confirmar: confirmar es lo que puede dejar
        // quedanTareas() en false y despertar al hilo que arma resultadosPorMes, asi que el
        // parcial debe estar ya en la lista antes de ese instante (si no, se arma sin el).
        ResultadoBalance balanceado = ConversionAnalitica.deIce(resultado);
        mes.parciales().put(balanceado.transformerId() + "|" + balanceado.mes(), balanceado);
        mes.cola().confirmarTarea(resultado.entregaId);
    }

    private void ejecutar(Ejecucion ejecucion, int anio, List<Integer> meses, Set<String> filtroTransformadores) {
        long inicioNanos = System.nanoTime();
        List<java.lang.management.MemoryPoolMXBean> heap = java.lang.management.ManagementFactory.getMemoryPoolMXBeans()
                .stream().filter(p -> p.getType() == java.lang.management.MemoryType.HEAP).toList();
        heap.forEach(java.lang.management.MemoryPoolMXBean::resetPeakUsage);
        try {
            TopologiaEnMemoria topologia = repositorioTopologia.cargar();
            List<ResultadoMes> resultadosPorMes = new ArrayList<>();
            int sinDatos = 0;
            for (int mes : meses) {
                List<ExtremosMedidor> extremos = lecturas.extremosDelMes(YearMonth.of(anio, mes));
                if (!filtroTransformadores.isEmpty()) {
                    extremos = extremos.stream().filter(e -> filtroTransformadores.contains(e.transformerId())).toList();
                }
                List<Tarea> tareas = MaestroAnalitica.crearTareas(mes, extremos);
                // Un transformador presente en extremos pero sin tarea no tenia macromedidor ese
                // mes (crearTareas lo omite): antes se perdia sin avisar, ahora se cuenta.
                long transformadoresConDatos = extremos.stream().map(ExtremosMedidor::transformerId).distinct().count();
                sinDatos += (int) transformadoresConDatos - tareas.size();
                ColaTrabajos cola = new ColaTrabajosEnMemoria(tareas, plazoReasignacionMs);
                Map<String, ResultadoBalance> parciales = new ConcurrentHashMap<>();
                ejecucion.mesActual.set(new MesEnCurso(cola, parciales));

                while (cola.quedanTareas()) {
                    cola.reasignarVencidas();
                    dormirBreve();
                }
                List<ResultadoBalance> resultadosDelMes = List.copyOf(parciales.values());
                var circuitos = MaestroAnalitica.consolidarPorCircuito(mes, resultadosDelMes, topologia);
                resultadosPorMes.add(new ResultadoMes(mes, resultadosDelMes, circuitos));
            }
            ejecucion.mesActual.set(null);

            ResultadoAnio resultado = new ResultadoAnio(resultadosPorMes, MaestroAnalitica.calcularHallazgos(resultadosPorMes));
            int totalTransformadores = resultadosPorMes.stream().mapToInt(m -> m.transformadores().size()).sum();
            int totalCircuitos = resultadosPorMes.stream().mapToInt(m -> m.circuitos().size()).sum();
            boolean esCorridaCompleta = filtroTransformadores.isEmpty();
            for (ResultadoMes mes : resultadosPorMes) {
                balance.guardarTransformadores(mes.transformadores());
                balance.guardarCircuitos(mes.circuitos());
            }
            int totalHallazgos = 0;
            if (esCorridaCompleta) {
                balance.reemplazarHallazgos(resultado.hallazgos());
                totalHallazgos = resultado.hallazgos().size();
            }

            ejecucion.duracionMs = (System.nanoTime() - inicioNanos) / 1_000_000;
            ejecucion.memoriaPicoMb = heap.stream().mapToLong(p -> p.getPeakUsage().getUsed()).sum() / (1024 * 1024);
            ejecucion.transformadoresCalculados = totalTransformadores;
            ejecucion.circuitosCalculados = totalCircuitos;
            ejecucion.sinDatos = sinDatos;
            ejecucion.hallazgosCount = totalHallazgos;
            ejecucion.fin = Instant.now();
            ejecucion.estado = EstadoEjecucionBalance.Completada;
            LOG.log(System.Logger.Level.INFO, "balance {0} completado: {1} ms, {2} transformadores, {3} hallazgos",
                    ejecucion.numero, ejecucion.duracionMs, totalTransformadores, totalHallazgos);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "balance " + ejecucion.numero + " fallo", e);
            ejecucion.duracionMs = (System.nanoTime() - inicioNanos) / 1_000_000;
            ejecucion.memoriaPicoMb = heap.stream().mapToLong(p -> p.getPeakUsage().getUsed()).sum() / (1024 * 1024);
            ejecucion.error = e.getMessage();
            ejecucion.fin = Instant.now();
            ejecucion.estado = EstadoEjecucionBalance.Fallida;
        }
    }

    private static void dormirBreve() {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static EjecucionBalance sinEjecucion() {
        return new EjecucionBalance(0, EstadoEjecucionBalance.SinEjecucion, "", "", 0, 0, 0, 0, 0, 0, 0, null);
    }

    private static EjecucionBalance aIce(Ejecucion e) {
        return new EjecucionBalance(e.numero, e.estado, e.inicio.toString(), e.fin == null ? "" : e.fin.toString(),
                e.duracionMs, e.cpuMs, e.memoriaPicoMb,
                e.transformadoresCalculados, e.circuitosCalculados, e.sinDatos, e.hallazgosCount, e.error);
    }
}
