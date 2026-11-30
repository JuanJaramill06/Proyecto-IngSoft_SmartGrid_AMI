package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class MaestroAnalitica {

    private MaestroAnalitica() {
    }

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

    public static ResultadoMes ejecutarMes(int mes, List<Tarea> tareas, int numWorkers,
                                            TopologiaEnMemoria topologia, long plazoReasignacionMs) {
        ColaTrabajos cola = new ColaTrabajosEnMemoria(tareas, plazoReasignacionMs);
        List<ResultadoBalance> resultados = ejecutarConCola(cola, numWorkers);
        return new ResultadoMes(mes, resultados, consolidarPorCircuito(mes, resultados, topologia));
    }

    static List<ResultadoBalance> ejecutarConCola(ColaTrabajos cola, int numWorkers) {
        if (numWorkers <= 0) {
            throw new IllegalArgumentException("numWorkers debe ser mayor que 0");
        }
        List<ResultadoBalance> resultados = new CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(numWorkers);
        List<Future<?>> workers = new ArrayList<>();
        for (int i = 0; i < numWorkers; i++) {
            workers.add(pool.submit(() -> new WorkerBalance().ejecutar(cola, resultados::add)));
        }

        while (cola.quedanTareas()) {
            cola.reasignarVencidas();
            dormirBreve();
        }
        esperar(workers);
        pool.shutdown();
        return List.copyOf(resultados);
    }

    static List<ResultadoBalanceCircuito> consolidarPorCircuito(int mes, List<ResultadoBalance> resultados,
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

    public static ResultadoAnio ejecutarAnio(int anio, List<Integer> meses, RepositorioLecturas lecturas,
                                              int numWorkers, TopologiaEnMemoria topologia,
                                              long plazoReasignacionMs) {
        return ejecutarAnio(anio, meses, lecturas, numWorkers, topologia, plazoReasignacionMs, Set.of());
    }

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
            List<RepositorioBalance.Medicion> ordenadas = entrada.getValue().stream()
                    .sorted(Comparator.comparingInt(ResultadoBalance::mes))
                    .map(r -> new RepositorioBalance.Medicion(r.mes(), r.clase(), r.perdidaPct()))
                    .toList();
            hallazgos.addAll(RepositorioBalance.detectarRachas(TipoHallazgo.TRANSFORMADOR, entrada.getKey(), ordenadas));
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
            List<RepositorioBalance.Medicion> ordenadas = entrada.getValue().stream()
                    .sorted(Comparator.comparingInt(ResultadoBalanceCircuito::mes))
                    .map(r -> new RepositorioBalance.Medicion(r.mes(), r.clase(), r.perdidaPct()))
                    .toList();
            hallazgos.addAll(RepositorioBalance.detectarRachas(TipoHallazgo.CIRCUITO, entrada.getKey(), ordenadas));
        }
        return hallazgos;
    }
}
