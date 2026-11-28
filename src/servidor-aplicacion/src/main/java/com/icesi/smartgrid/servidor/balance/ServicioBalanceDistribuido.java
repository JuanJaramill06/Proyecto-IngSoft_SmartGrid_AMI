package com.icesi.smartgrid.servidor.balance;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.distribuido.maestro.MaestroAnalitica;
import com.icesi.smartgrid.distribuido.maestro.ResultadoAnio;
import com.icesi.smartgrid.distribuido.maestro.ResultadoMes;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.servidor.red.ContextoRed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.ThreadMXBean;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Balance de energia anual del lado distribuido (docs/specs/06-analitica.md,
 * 08-aplicacion.md, RF-13 "misma API"): la misma {@link Solicitud}/{@link Ejecucion} que el
 * monolito, pero por dentro reparte el calculo de cada mes con
 * {@link MaestroAnalitica#ejecutarAnio} (maestro-analitica + worker-balance) en vez del
 * recorrido secuencial de un solo hilo (RF-22).
 *
 * <p>Corre en UN hilo de fondo (igual que el monolito: una sola ejecucion a la vez; adentro de
 * esa ejecucion, {@code MaestroAnalitica} si reparte entre varios workers). El tiempo total
 * (RF-23) siempre es exacto; el CPU reportado es el del hilo que orquesta, no la suma de los
 * workers, asi que subestima el trabajo real repartido entre ellos — una limitacion conocida,
 * el dato que si compara limpiamente entre 1/2/3 workers (E6) es la duracion.</p>
 */
@Service
public class ServicioBalanceDistribuido {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioBalanceDistribuido.class);

    /** Cuanto espera el Maestro una tarea entregada sin confirmar antes de reasignarla (RF-29). */
    private static final long PLAZO_REASIGNACION_MS = 2_000;

    public enum EstadoEjecucion { EN_CURSO, COMPLETADA, FALLIDA }

    /** Igual forma que la {@code Solicitud} del monolito (RF-13). Vacio = todo. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Solicitud(Set<Integer> meses, Set<String> transformadores) {

        public Solicitud {
            meses = meses == null ? Set.of() : Set.copyOf(meses);
            transformadores = transformadores == null ? Set.of() : Set.copyOf(transformadores);
        }

        boolean esCompleta() {
            return meses.isEmpty() && transformadores.isEmpty();
        }

        private List<Integer> mesesAEjecutar() {
            return meses.isEmpty() ? List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12) : meses.stream().sorted().toList();
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Ejecucion(long numero, EstadoEjecucion estado, Solicitud solicitud, Instant inicio, Instant fin,
                            Long duracionMs, Long cpuMs, Long memoriaPicoMb, int transformadoresCalculados,
                            int circuitosCalculados, int hallazgos, String error) {
    }

    private final ContextoRed contexto;
    private final RepositorioLecturas lecturas;
    private final RepositorioBalance balance;
    private final int anio;
    private final int numWorkers;
    private final ExecutorService hilo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "balance-anual-distribuido");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<Ejecucion> ultima = new AtomicReference<>();
    private long contador;

    public ServicioBalanceDistribuido(ContextoRed contexto, RepositorioLecturas lecturas, RepositorioBalance balance,
                                      @Value("${smartgrid.balance.anio:2025}") int anio,
                                      @Value("${smartgrid.balance.workers:3}") int numWorkers) {
        this.contexto = contexto;
        this.lecturas = lecturas;
        this.balance = balance;
        this.anio = anio;
        this.numWorkers = numWorkers;
    }

    /** @return la ejecucion EN_CURSO, o vacio si ya hay una corriendo */
    public synchronized Optional<Ejecucion> lanzar(Solicitud solicitud) {
        Ejecucion actual = ultima.get();
        if (actual != null && actual.estado() == EstadoEjecucion.EN_CURSO) {
            return Optional.empty();
        }
        Ejecucion inicial = new Ejecucion(++contador, EstadoEjecucion.EN_CURSO, solicitud, Instant.now(),
                null, null, null, null, 0, 0, 0, null);
        ultima.set(inicial);
        hilo.submit(() -> ultima.set(ejecutar(inicial)));
        return Optional.of(inicial);
    }

    public Optional<Ejecucion> ultimaEjecucion() {
        return Optional.ofNullable(ultima.get());
    }

    private Ejecucion ejecutar(Ejecucion inicial) {
        Solicitud solicitud = inicial.solicitud();
        ThreadMXBean hilos = ManagementFactory.getThreadMXBean();
        List<MemoryPoolMXBean> heap = ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(p -> p.getType() == MemoryType.HEAP).toList();
        heap.forEach(MemoryPoolMXBean::resetPeakUsage);
        long cpuInicio = hilos.getCurrentThreadCpuTime();
        long relojInicio = System.nanoTime();
        try {
            TopologiaEnMemoria topologia = contexto.exigir();
            ResultadoAnio resultado = MaestroAnalitica.ejecutarAnio(anio, solicitud.mesesAEjecutar(), lecturas,
                    numWorkers, topologia, PLAZO_REASIGNACION_MS, solicitud.transformadores());

            int totalTransformadores = 0;
            int totalCircuitos = 0;
            List<ResultadoMes> meses = resultado.meses();
            for (ResultadoMes mes : meses) {
                balance.guardarTransformadores(mes.transformadores());
                balance.guardarCircuitos(mes.circuitos());
                totalTransformadores += mes.transformadores().size();
                totalCircuitos += mes.circuitos().size();
            }
            int totalHallazgos = 0;
            if (solicitud.esCompleta()) {
                balance.reemplazarHallazgos(resultado.hallazgos());
                totalHallazgos = resultado.hallazgos().size();
            }

            Ejecucion fin = cerrar(inicial, EstadoEjecucion.COMPLETADA, relojInicio, cpuInicio, hilos, heap,
                    totalTransformadores, totalCircuitos, totalHallazgos, null);
            LOG.info("balance distribuido {} completado: {} ms, {} workers, {} resultados, {} hallazgos",
                    fin.numero(), fin.duracionMs(), numWorkers, fin.transformadoresCalculados(), fin.hallazgos());
            return fin;
        } catch (RuntimeException e) {
            LOG.error("balance distribuido {} fallo", inicial.numero(), e);
            return cerrar(inicial, EstadoEjecucion.FALLIDA, relojInicio, cpuInicio, hilos, heap, 0, 0, 0,
                    e.getMessage());
        }
    }

    private Ejecucion cerrar(Ejecucion inicial, EstadoEjecucion estado, long relojInicio, long cpuInicio,
                             ThreadMXBean hilos, List<MemoryPoolMXBean> heap, int transformadores, int circuitos,
                             int hallazgos, String error) {
        long duracionMs = (System.nanoTime() - relojInicio) / 1_000_000;
        long cpuMs = (hilos.getCurrentThreadCpuTime() - cpuInicio) / 1_000_000;
        long picoMb = heap.stream().mapToLong(p -> p.getPeakUsage().getUsed()).sum() / (1024 * 1024);
        return new Ejecucion(inicial.numero(), estado, inicial.solicitud(), inicial.inicio(), Instant.now(),
                duracionMs, cpuMs, picoMb, transformadores, circuitos, hallazgos, error);
    }
}
