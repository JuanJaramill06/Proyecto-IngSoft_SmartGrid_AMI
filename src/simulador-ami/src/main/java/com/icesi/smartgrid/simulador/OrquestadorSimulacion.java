package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Corre los dispositivos simulados concurrentemente (docs/specs/05-simulador.md: cada
 * dispositivo es un nodo de borde SISD con su propia secuencia; la concurrencia viene de un
 * pool de hilos con varios dispositivos a la vez). Un medidor/macromedidor manda telemetria a
 * {@code /api/datagramas}; una terminal de campo manda eventos a {@code /api/eventos}
 * (RF-19b), siempre con un {@code event_code} distinto de NORMAL.
 *
 * <p>La tasa pedida (RF-14/15) es la del conjunto completo: se reparte por igual entre los
 * dispositivos, asi que cada uno sostiene {@code tasa / numDispositivos} mensajes por segundo
 * durante {@code duracion} segundos.</p>
 */
public class OrquestadorSimulacion {

    private final List<GeneradorDispositivo> dispositivos;
    private final ParametrosSimulacion parametros;
    private final Emisor emisor;
    private final EscritorMetricas escritor;

    public OrquestadorSimulacion(List<GeneradorDispositivo> dispositivos, ParametrosSimulacion parametros,
                                  Emisor emisor, EscritorMetricas escritor) {
        if (dispositivos.isEmpty()) {
            throw new IllegalArgumentException("se necesita al menos un dispositivo simulado");
        }
        this.dispositivos = dispositivos;
        this.parametros = parametros;
        this.emisor = emisor;
        this.escritor = escritor;
    }

    public ReporteCorrida ejecutar() {
        double tasaPorDispositivo = parametros.tasaMsgPorSegundo() / dispositivos.size();
        long intervaloNanos = ProgramadorTasa.intervaloNanos(tasaPorDispositivo);
        long mensajesPorDispositivo = Math.max(1,
                ProgramadorTasa.totalMensajesEsperados(tasaPorDispositivo, parametros.duracionSegundos()));

        AtomicLong totalEnviados = new AtomicLong();
        AtomicLong totalExitosos = new AtomicLong();
        AtomicLong totalRechazados = new AtomicLong();

        ExecutorService pool = Executors.newFixedThreadPool(dispositivos.size());
        long inicioNanos = System.nanoTime();
        try {
            List<Future<?>> tareas = new ArrayList<>();
            for (int i = 0; i < dispositivos.size(); i++) {
                GeneradorDispositivo dispositivo = dispositivos.get(i);
                int indice = i;
                tareas.add(pool.submit(() -> correrDispositivo(dispositivo, indice, mensajesPorDispositivo,
                        intervaloNanos, totalEnviados, totalExitosos, totalRechazados)));
            }
            for (Future<?> tarea : tareas) {
                tarea.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new RuntimeException("fallo un dispositivo simulado", e.getCause());
        } finally {
            pool.shutdown();
        }
        long duracionNanosReal = System.nanoTime() - inicioNanos;

        double tasaReal = ProgramadorTasa.tasaReal(totalEnviados.get(), duracionNanosReal);
        return new ReporteCorrida(parametros.tasaMsgPorSegundo(), tasaReal,
                ProgramadorTasa.dentroDeTolerancia(parametros.tasaMsgPorSegundo(), tasaReal),
                totalEnviados.get(), totalExitosos.get(), totalRechazados.get());
    }

    private void correrDispositivo(GeneradorDispositivo dispositivo, int indice, long mensajesPorDispositivo,
                                    long intervaloNanos, AtomicLong totalEnviados, AtomicLong totalExitosos,
                                    AtomicLong totalRechazados) {
        boolean esTerminal = TipoDispositivo.deducir(dispositivo.meterId()) == TipoDispositivo.TERMINAL_CAMPO;
        InyectorCriticos inyector = new InyectorCriticos(
                esTerminal ? 1.0 : parametros.pctCriticos(),
                parametros.semilla() + 1000 + indice);

        for (long n = 0; n < mensajesPorDispositivo; n++) {
            Datagrama lectura = dispositivo.siguiente(Instant.now());
            ResultadoEnvio resultado = esTerminal
                    ? emisor.enviarEventoCampo(inyector.aplicar(lectura), "TERMINAL", null)
                    : emisor.enviarDatagrama(inyector.aplicar(lectura));

            escritor.registrar(resultado);
            totalEnviados.incrementAndGet();
            if (resultado.exito()) {
                totalExitosos.incrementAndGet();
            } else {
                totalRechazados.incrementAndGet();
            }
            dormir(intervaloNanos);
        }
    }

    private static void dormir(long nanos) {
        try {
            TimeUnit.NANOSECONDS.sleep(nanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
