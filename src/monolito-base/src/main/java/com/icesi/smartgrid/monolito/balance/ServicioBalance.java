package com.icesi.smartgrid.monolito.balance;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.Hallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.TipoHallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas.ExtremosMedidor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.ThreadMXBean;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Balance de energia anual del monolito (docs/specs/04 RF-12 y 06): un solo hilo recorre los
 * meses en orden. Por cada mes, una consulta trae el minimo y maximo de cada medidor de toda
 * la particion; con eso {@link CalculadorBalance} (nucleo, el mismo que usan los workers del
 * distribuido) calcula cada transformador y consolida cada circuito.
 *
 * <p>Una ejecucion del ano completo puede tardar mucho (47 GB en un HDD), asi que no se hace
 * dentro de la peticion HTTP: corre en UN hilo de fondo y la API consulta su estado. Solo
 * una ejecucion a la vez. Mide tiempo, CPU y memoria pico (RF-23, AC-04-3).</p>
 */
@Service
public class ServicioBalance {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioBalance.class);

    public enum EstadoEjecucion { EN_CURSO, COMPLETADA, FALLIDA }

    /** Que se pidio calcular. Vacio = todo (12 meses, todos los transformadores). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Solicitud(Set<Integer> meses, Set<String> transformadores) {

        public Solicitud {
            meses = meses == null ? Set.of() : Set.copyOf(meses);
            transformadores = transformadores == null ? Set.of() : Set.copyOf(transformadores);
        }

        /** RF-24b: un subconjunto es el modo demo; no toca los hallazgos del ano completo. */
        boolean esCompleta() {
            return meses.isEmpty() && transformadores.isEmpty();
        }
    }

    /** Estado y medicion de una ejecucion (lo que va a la tabla de E6). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Ejecucion(long numero, EstadoEjecucion estado, Solicitud solicitud, Instant inicio, Instant fin,
                            Long duracionMs, Long cpuMs, Long memoriaPicoMb, int transformadoresCalculados,
                            int circuitosCalculados, int sinDatos, int hallazgos, String error) {
    }

    private final ContextoRed contexto;
    private final RepositorioLecturas lecturas;
    private final RepositorioBalance balance;
    private final int anio;
    private final CalculadorBalance calculador = new CalculadorBalance();
    // Un solo hilo: el monolito calcula en serie (RF-12). El distribuido reparte entre workers.
    private final ExecutorService hilo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "balance-anual");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<Ejecucion> ultima = new AtomicReference<>();
    private long contador;

    public ServicioBalance(ContextoRed contexto, RepositorioLecturas lecturas, RepositorioBalance balance,
                           @Value("${smartgrid.balance.anio:2025}") int anio) {
        this.contexto = contexto;
        this.lecturas = lecturas;
        this.balance = balance;
        this.anio = anio;
    }

    // ------------------------------------------------------------------ API

    /**
     * Lanza una ejecucion en el hilo de fondo.
     *
     * @return la ejecucion EN_CURSO, o vacio si ya hay una corriendo
     */
    public synchronized Optional<Ejecucion> lanzar(Solicitud solicitud) {
        Ejecucion actual = ultima.get();
        if (actual != null && actual.estado() == EstadoEjecucion.EN_CURSO) {
            return Optional.empty();
        }
        Ejecucion inicial = new Ejecucion(++contador, EstadoEjecucion.EN_CURSO, solicitud, Instant.now(),
                null, null, null, null, 0, 0, 0, 0, null);
        ultima.set(inicial);
        hilo.submit(() -> ultima.set(ejecutar(inicial)));
        return Optional.of(inicial);
    }

    public Optional<Ejecucion> ultimaEjecucion() {
        return Optional.ofNullable(ultima.get());
    }

    // ------------------------------------------------------------------ calculo

    private Ejecucion ejecutar(Ejecucion inicial) {
        Solicitud solicitud = inicial.solicitud();
        ThreadMXBean hilos = ManagementFactory.getThreadMXBean();
        List<MemoryPoolMXBean> heap = ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(p -> p.getType() == MemoryType.HEAP).toList();
        heap.forEach(MemoryPoolMXBean::resetPeakUsage);
        long cpuInicio = hilos.getCurrentThreadCpuTime();
        long relojInicio = System.nanoTime();
        try {
            TopologiaEnMemoria topologia = contexto.exigir().topologia();
            List<ResultadoBalance> todosLosTransformadores = new ArrayList<>();
            List<ResultadoBalanceCircuito> todosLosCircuitos = new ArrayList<>();
            int sinDatos = 0;

            for (int mes = 1; mes <= 12; mes++) {
                if (!solicitud.meses().isEmpty() && !solicitud.meses().contains(mes)) {
                    continue;
                }
                Calculo delMes = calcularMes(YearMonth.of(anio, mes), solicitud.transformadores(), topologia);
                balance.guardarTransformadores(delMes.transformadores());
                balance.guardarCircuitos(delMes.circuitos());
                todosLosTransformadores.addAll(delMes.transformadores());
                todosLosCircuitos.addAll(delMes.circuitos());
                sinDatos += delMes.sinDatos();
            }

            int hallazgos = 0;
            if (solicitud.esCompleta()) {
                List<Hallazgo> encontrados = new ArrayList<>(hallazgosDe(TipoHallazgo.TRANSFORMADOR,
                        todosLosTransformadores.stream().collect(Collectors.groupingBy(ResultadoBalance::transformerId,
                                TreeMap::new, Collectors.toMap(ResultadoBalance::mes, ResultadoBalance::perdidaPct)))));
                encontrados.addAll(hallazgosDe(TipoHallazgo.CIRCUITO,
                        todosLosCircuitos.stream().collect(Collectors.groupingBy(ResultadoBalanceCircuito::circuitoId,
                                TreeMap::new, Collectors.toMap(ResultadoBalanceCircuito::mes,
                                        ResultadoBalanceCircuito::perdidaPct)))));
                balance.reemplazarHallazgos(encontrados);
                hallazgos = encontrados.size();
            }

            Ejecucion fin = cerrar(inicial, EstadoEjecucion.COMPLETADA, relojInicio, cpuInicio, hilos, heap,
                    todosLosTransformadores.size(), todosLosCircuitos.size(), sinDatos, hallazgos, null);
            LOG.info("balance {} completado: {} ms, {} ms de CPU, {} MB de heap pico, {} resultados, {} hallazgos",
                    fin.numero(), fin.duracionMs(), fin.cpuMs(), fin.memoriaPicoMb(),
                    fin.transformadoresCalculados(), fin.hallazgos());
            return fin;
        } catch (RuntimeException e) {
            LOG.error("balance {} fallo", inicial.numero(), e);
            return cerrar(inicial, EstadoEjecucion.FALLIDA, relojInicio, cpuInicio, hilos, heap, 0, 0, 0, 0,
                    e.getMessage());
        }
    }

    private record Calculo(List<ResultadoBalance> transformadores, List<ResultadoBalanceCircuito> circuitos,
                           int sinDatos) {
    }

    /** Un mes: una consulta a la particion, luego todo en memoria. */
    private Calculo calcularMes(YearMonth mes, Set<String> filtro, TopologiaEnMemoria topologia) {
        Map<String, List<ExtremosMedidor>> porTransformador = lecturas.extremosDelMes(mes).stream()
                .filter(e -> filtro.isEmpty() || filtro.contains(e.transformerId()))
                .collect(Collectors.groupingBy(ExtremosMedidor::transformerId, TreeMap::new, Collectors.toList()));

        List<ResultadoBalance> transformadores = new ArrayList<>();
        int sinDatos = 0;
        for (Map.Entry<String, List<ExtremosMedidor>> entrada : porTransformador.entrySet()) {
            Optional<ExtremosMedidor> macro = entrada.getValue().stream().filter(ExtremosMedidor::esMacro).findFirst();
            if (macro.isEmpty()) {
                sinDatos++;   // sin macromedidor no hay energia inyectada que comparar
                continue;
            }
            List<Collection<Double>> medidores = entrada.getValue().stream().filter(e -> !e.esMacro())
                    .map(e -> (Collection<Double>) e.comoLecturas()).toList();
            transformadores.add(calculador.balance(entrada.getKey(), mes.getMonthValue(),
                    macro.get().comoLecturas(), medidores));
        }

        // Consolidar por circuito (la "dependencia separable" que en el distribuido hace el maestro).
        Map<String, List<ResultadoBalance>> porCircuito = new TreeMap<>();
        for (ResultadoBalance r : transformadores) {
            topologia.circuitoDelTransformador(r.transformerId())
                    .ifPresent(c -> porCircuito.computeIfAbsent(c, k -> new ArrayList<>()).add(r));
        }
        List<ResultadoBalanceCircuito> circuitos = porCircuito.entrySet().stream()
                .map(e -> calculador.consolidarCircuito(e.getKey(), mes.getMonthValue(), e.getValue()))
                .toList();
        return new Calculo(transformadores, circuitos, sinDatos);
    }

    /**
     * D-13: rachas de al menos 3 meses CONSECUTIVOS en ALTO_RIESGO. Unica implementacion de la
     * regla (D-05, "misma logica en las dos arquitecturas"): delega en
     * {@link RepositorioBalance#detectarRachas}, la misma que usa el distribuido
     * ({@code MaestroAnalitica}); antes cada arquitectura tenia su propia copia.
     */
    static List<Hallazgo> hallazgosDe(TipoHallazgo tipo, Map<String, Map<Integer, Double>> perdidaPorEntidadYMes) {
        List<Hallazgo> hallazgos = new ArrayList<>();
        perdidaPorEntidadYMes.forEach((entidad, perdidaPorMes) -> {
            List<RepositorioBalance.Medicion> ordenadas = new TreeMap<>(perdidaPorMes).entrySet().stream()
                    .map(m -> new RepositorioBalance.Medicion(m.getKey(), ClaseRiesgo.clasificar(m.getValue()), m.getValue()))
                    .toList();
            hallazgos.addAll(RepositorioBalance.detectarRachas(tipo, entidad, ordenadas));
        });
        return hallazgos;
    }

    private Ejecucion cerrar(Ejecucion inicial, EstadoEjecucion estado, long relojInicio, long cpuInicio,
                             ThreadMXBean hilos, List<MemoryPoolMXBean> heap, int transformadores, int circuitos,
                             int sinDatos, int hallazgos, String error) {
        long duracionMs = (System.nanoTime() - relojInicio) / 1_000_000;
        long cpuMs = (hilos.getCurrentThreadCpuTime() - cpuInicio) / 1_000_000;
        long picoMb = heap.stream().mapToLong(p -> p.getPeakUsage().getUsed()).sum() / (1024 * 1024);
        return new Ejecucion(inicial.numero(), estado, inicial.solicitud(), inicial.inicio(), Instant.now(),
                duracionMs, cpuMs, picoMb, transformadores, circuitos, sinDatos, hallazgos, error);
    }
}
