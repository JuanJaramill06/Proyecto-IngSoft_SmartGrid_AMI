package com.icesi.smartgrid.distribuido.maestro;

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

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * {@code maestro-analitica} (13 §9): createTasks/getTask/addPartialResult/processPartialResult,
 * mas la corrida de varios meses, los hallazgos de fuga/hurto continuo (D-13) y la persistencia
 * de resultados ({@code escritor-resultados}).
 *
 * <p>Las fuentes de datos ({@code cargador-listado-red} = {@code RepositorioTopologia},
 * {@code lector-historico} = {@code RepositorioLecturas}) ya existen en {@code nucleo}
 * (propiedad de B); el Maestro solo las consume, no las reimplementa.</p>
 */
public final class MaestroAnalitica {

    private MaestroAnalitica() {
    }

    /**
     * RF-28: una tarea autocontenida por transformador, con su macro y sus medidores de ese
     * mes. Un transformador sin lectura de su macromedidor en el mes no tiene como calcularse
     * (no hay energia inyectada de referencia) y se omite: {@code processPartialResult} lo
     * reporta aparte en vez de fallar toda la corrida.
     */
    public static List<Tarea> crearTareas(int mes, List<ExtremosMedidor> extremosDelMes) {
        Map<String, List<ExtremosMedidor>> porTransformador = new LinkedHashMap<>();
        for (ExtremosMedidor extremo : extremosDelMes) {
            porTransformador.computeIfAbsent(extremo.transformerId(), id -> new ArrayList<>()).add(extremo);
        }

        List<Tarea> tareas = new ArrayList<>();
        for (Map.Entry<String, List<ExtremosMedidor>> entrada : porTransformador.entrySet()) {
            ExtremosMedidor macro = null;
            List<ExtremosMedidor> medidores = new ArrayList<>();
            for (ExtremosMedidor extremo : entrada.getValue()) {
                if (extremo.esMacro()) {
                    macro = extremo;
                } else {
                    medidores.add(extremo);
                }
            }
            if (macro != null) {
                tareas.add(new Tarea(entrada.getKey(), mes, macro, medidores));
            }
        }
        return tareas;
    }

    /**
     * {@code getTask}/{@code addPartialResult}/{@code processPartialResult} (13 §9): lanza
     * {@code numWorkers} hilos de {@code worker-balance} contra una {@link ColaDeTareas}
     * compartida, espera a que se procesen todas (reasignando las que un worker no confirme,
     * RF-29) y consolida por circuito ({@code consolidador-circuitos}, el <i>reduce</i> que la
     * dependencia cruzada entre transformadores de un mismo circuito saca de los workers).
     *
     * @param plazoReasignacionMs cuanto espera una tarea entregada sin confirmar antes de
     *                            volver a la cola (RF-29); corto en pruebas, mas holgado en
     *                            produccion
     */
    public static ResultadoMes ejecutarMes(int mes, List<Tarea> tareas, int numWorkers,
                                            TopologiaEnMemoria topologia, long plazoReasignacionMs) {
        ColaDeTareas cola = new ColaDeTareas(tareas, plazoReasignacionMs);
        List<ResultadoBalance> resultados = ejecutarConCola(cola, numWorkers);
        return new ResultadoMes(mes, resultados, consolidarPorCircuito(mes, resultados, topologia));
    }

    /**
     * La parte de {@code ejecutarMes} que lanza los workers contra una cola ya construida, sin
     * consolidar por circuito. Separado para que las pruebas de RF-29/AC-07-3 puedan preparar
     * la {@link ColaDeTareas} a mano (por ejemplo, tomar una entrega y no confirmarla, como si
     * ese worker se hubiera caido) antes de lanzar la corrida real.
     */
    static List<ResultadoBalance> ejecutarConCola(ColaDeTareas cola, int numWorkers) {
        if (numWorkers <= 0) {
            throw new IllegalArgumentException("numWorkers debe ser mayor que 0");
        }
        List<ResultadoBalance> resultados = new CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(numWorkers);
        List<Future<?>> workers = new ArrayList<>();
        for (int i = 0; i < numWorkers; i++) {
            workers.add(pool.submit(() -> new WorkerBalance().ejecutar(cola, resultados::add)));
        }

        // El Maestro vigila mientras falte trabajo: reasigna lo que vencio sin confirmar
        // (RF-29) hasta que la cola quede vacia; los workers vivos siguen pidiendo tarea.
        while (cola.quedanTareas()) {
            cola.reasignarVencidas();
            dormirBreve();
        }
        esperar(workers);
        pool.shutdown();
        return List.copyOf(resultados);
    }

    /** {@code consolidador-circuitos}: agrupa los resultados por transformador en su circuito. */
    private static List<ResultadoBalanceCircuito> consolidarPorCircuito(int mes, List<ResultadoBalance> resultados,
                                                                          TopologiaEnMemoria topologia) {
        Map<String, List<ResultadoBalance>> porCircuito = new LinkedHashMap<>();
        for (ResultadoBalance resultado : resultados) {
            topologia.circuitoDelTransformador(resultado.transformerId())
                    .ifPresent(circuitoId -> porCircuito.computeIfAbsent(circuitoId, id -> new ArrayList<>())
                            .add(resultado));
        }
        CalculadorBalance calculador = new CalculadorBalance();
        List<ResultadoBalanceCircuito> circuitos = new ArrayList<>();
        for (Map.Entry<String, List<ResultadoBalance>> entrada : porCircuito.entrySet()) {
            circuitos.add(calculador.consolidarCircuito(entrada.getKey(), mes, entrada.getValue()));
        }
        return circuitos;
    }

    private static void esperar(List<Future<?>> workers) {
        for (Future<?> worker : workers) {
            try {
                worker.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                throw new RuntimeException("fallo un worker-balance", e.getCause());
            }
        }
    }

    private static void dormirBreve() {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ RF-24/D-13: varios meses

    /**
     * Corre el balance distribuido de cada mes de {@code meses} (RF-22: el equivalente
     * distribuido del recorrido secuencial del monolito) y calcula los hallazgos de fuga/hurto
     * continuo (D-13) sobre el conjunto. {@code lector-historico} ({@link RepositorioLecturas})
     * trae los extremos de cada mes; no hace falta traer las ~86 400 lecturas por medidor a la
     * JVM (ya lo resuelve esa consulta, ver su javadoc).
     */
    public static ResultadoAnio ejecutarAnio(int anio, List<Integer> meses, RepositorioLecturas lecturas,
                                              int numWorkers, TopologiaEnMemoria topologia,
                                              long plazoReasignacionMs) {
        return ejecutarAnio(anio, meses, lecturas, numWorkers, topologia, plazoReasignacionMs, Set.of());
    }

    /**
     * RF-24b (modo demo, API 08): {@code filtroTransformadores} vacio corre el ano completo;
     * no vacio limita cada mes a esos transformadores, igual que {@code Solicitud} en
     * {@code servidor-aplicacion}/monolito.
     */
    public static ResultadoAnio ejecutarAnio(int anio, List<Integer> meses, RepositorioLecturas lecturas,
                                              int numWorkers, TopologiaEnMemoria topologia,
                                              long plazoReasignacionMs, Set<String> filtroTransformadores) {
        List<ResultadoMes> resultadosPorMes = new ArrayList<>();
        for (int mes : meses) {
            List<ExtremosMedidor> extremos = lecturas.extremosDelMes(YearMonth.of(anio, mes));
            if (!filtroTransformadores.isEmpty()) {
                extremos = extremos.stream().filter(e -> filtroTransformadores.contains(e.transformerId())).toList();
            }
            List<Tarea> tareas = crearTareas(mes, extremos);
            resultadosPorMes.add(ejecutarMes(mes, tareas, numWorkers, topologia, plazoReasignacionMs));
        }
        return new ResultadoAnio(resultadosPorMes, calcularHallazgos(resultadosPorMes));
    }

    /** {@code escritor-resultados}: persiste transformadores, circuitos y hallazgos de la corrida. */
    public static void persistir(ResultadoAnio resultado, RepositorioBalance repositorio) {
        for (ResultadoMes mes : resultado.meses()) {
            repositorio.guardarTransformadores(mes.transformadores());
            repositorio.guardarCircuitos(mes.circuitos());
        }
        repositorio.reemplazarHallazgos(resultado.hallazgos());
    }

    /**
     * RF-24b (modo demo): conserva solo los primeros {@code limite} transformadores distintos
     * (en el orden en que aparecen) para una corrida chica en vivo, ademas de la corrida del
     * ano completo ya medida.
     */
    public static List<ExtremosMedidor> limitarATransformadores(List<ExtremosMedidor> extremosDelMes, int limite) {
        if (limite <= 0) {
            throw new IllegalArgumentException("limite debe ser mayor que 0");
        }
        Set<String> admitidos = new LinkedHashSet<>();
        List<ExtremosMedidor> resultado = new ArrayList<>();
        for (ExtremosMedidor extremo : extremosDelMes) {
            if (!admitidos.contains(extremo.transformerId()) && admitidos.size() >= limite) {
                continue;
            }
            admitidos.add(extremo.transformerId());
            resultado.add(extremo);
        }
        return resultado;
    }

    /** Visible al paquete para que las pruebas cubran los hallazgos sin necesitar una base. */
    static List<Hallazgo> calcularHallazgos(List<ResultadoMes> resultadosPorMes) {
        List<Hallazgo> hallazgos = new ArrayList<>();
        hallazgos.addAll(hallazgosDeTransformadores(resultadosPorMes));
        hallazgos.addAll(hallazgosDeCircuitos(resultadosPorMes));
        return hallazgos;
    }

    private static List<Hallazgo> hallazgosDeTransformadores(List<ResultadoMes> resultadosPorMes) {
        Map<String, List<ResultadoBalance>> porTransformador = new LinkedHashMap<>();
        for (ResultadoMes mes : resultadosPorMes) {
            for (ResultadoBalance r : mes.transformadores()) {
                porTransformador.computeIfAbsent(r.transformerId(), id -> new ArrayList<>()).add(r);
            }
        }
        List<Hallazgo> hallazgos = new ArrayList<>();
        for (Map.Entry<String, List<ResultadoBalance>> entrada : porTransformador.entrySet()) {
            List<Medicion> ordenadas = entrada.getValue().stream()
                    .sorted(Comparator.comparingInt(ResultadoBalance::mes))
                    .map(r -> new Medicion(r.mes(), r.clase(), r.perdidaPct()))
                    .toList();
            hallazgos.addAll(detectarRachas(TipoHallazgo.TRANSFORMADOR, entrada.getKey(), ordenadas));
        }
        return hallazgos;
    }

    private static List<Hallazgo> hallazgosDeCircuitos(List<ResultadoMes> resultadosPorMes) {
        Map<String, List<ResultadoBalanceCircuito>> porCircuito = new LinkedHashMap<>();
        for (ResultadoMes mes : resultadosPorMes) {
            for (ResultadoBalanceCircuito r : mes.circuitos()) {
                porCircuito.computeIfAbsent(r.circuitoId(), id -> new ArrayList<>()).add(r);
            }
        }
        List<Hallazgo> hallazgos = new ArrayList<>();
        for (Map.Entry<String, List<ResultadoBalanceCircuito>> entrada : porCircuito.entrySet()) {
            List<Medicion> ordenadas = entrada.getValue().stream()
                    .sorted(Comparator.comparingInt(ResultadoBalanceCircuito::mes))
                    .map(r -> new Medicion(r.mes(), r.clase(), r.perdidaPct()))
                    .toList();
            hallazgos.addAll(detectarRachas(TipoHallazgo.CIRCUITO, entrada.getKey(), ordenadas));
        }
        return hallazgos;
    }

    private record Medicion(int mes, ClaseRiesgo clase, double perdidaPct) {
    }

    /** D-13: racha de >= 3 meses consecutivos en ALTO_RIESGO (un hueco o un mes NORMAL la corta). */
    private static List<Hallazgo> detectarRachas(TipoHallazgo tipo, String entidadId, List<Medicion> ordenadas) {
        List<Hallazgo> hallazgos = new ArrayList<>();
        Integer inicio = null;
        Integer mesAnterior = null;
        List<Double> perdidasEnCurso = new ArrayList<>();

        for (Medicion medicion : ordenadas) {
            boolean continuaLaRachaAbierta = inicio != null && mesAnterior != null
                    && medicion.mes() == mesAnterior + 1 && medicion.clase() == ClaseRiesgo.ALTO_RIESGO;
            if (continuaLaRachaAbierta) {
                perdidasEnCurso.add(medicion.perdidaPct());
            } else {
                cerrarRachaSiCalifica(hallazgos, tipo, entidadId, inicio, mesAnterior, perdidasEnCurso);
                if (medicion.clase() == ClaseRiesgo.ALTO_RIESGO) {
                    inicio = medicion.mes();
                    perdidasEnCurso = new ArrayList<>(List.of(medicion.perdidaPct()));
                } else {
                    inicio = null;
                    perdidasEnCurso = new ArrayList<>();
                }
            }
            mesAnterior = medicion.mes();
        }
        cerrarRachaSiCalifica(hallazgos, tipo, entidadId, inicio, mesAnterior, perdidasEnCurso);
        return hallazgos;
    }

    private static void cerrarRachaSiCalifica(List<Hallazgo> hallazgos, TipoHallazgo tipo, String entidadId,
                                                Integer inicio, Integer fin, List<Double> perdidas) {
        if (inicio != null && perdidas.size() >= 3) {
            double media = perdidas.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            hallazgos.add(new Hallazgo(tipo, entidadId, inicio, fin, media));
        }
    }
}
