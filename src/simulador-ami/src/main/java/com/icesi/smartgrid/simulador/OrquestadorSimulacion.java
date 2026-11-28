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

/**
 * Corre los dispositivos simulados concurrentemente (docs/specs/05-simulador.md: cada
 * dispositivo es un nodo de borde SISD con su propia secuencia; la concurrencia viene de un
 * pool de hilos con varios dispositivos a la vez). Un medidor/macromedidor manda telemetria a
 * {@code /api/datagramas}; una terminal de campo manda eventos a {@code /api/eventos}
 * (RF-19b), siempre con un {@code event_code} distinto de NORMAL.
 *
 * <p>La tasa pedida (RF-14/15) es la del conjunto completo: se reparte por igual entre los
 * dispositivos, asi que cada uno sostiene {@code tasa / numDispositivos} mensajes por segundo
 * durante {@code duracion} segundos. Cada dispositivo envia en instantes fijos desde el inicio
 * (y desfasado de los demas para no disparar todos a la vez); el envio en si lo hace el
 * {@link Despachador}, asi que la lentitud del servidor no baja la tasa ofrecida (AC-05-1).</p>
 */
public class OrquestadorSimulacion {

    /** Margen para que terminen los envios en cola despues de la ultima generacion. */
    static final long ESPERA_FINAL_SEGUNDOS = 120;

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

        Despachador despachador = new Despachador(emisor, escritor, parametros.concurrencia());
        ExecutorService generadores = Executors.newFixedThreadPool(dispositivos.size());
        long inicioNanos = System.nanoTime();
        try {
            List<Future<?>> tareas = new ArrayList<>();
            for (int i = 0; i < dispositivos.size(); i++) {
                GeneradorDispositivo dispositivo = dispositivos.get(i);
                int indice = i;
                // Desfase uniforme: el dispositivo i arranca i/N de su intervalo despues del inicio.
                long desfaseNanos = intervaloNanos / dispositivos.size() * indice;
                tareas.add(generadores.submit(() -> correrDispositivo(dispositivo, indice, mensajesPorDispositivo,
                        inicioNanos + desfaseNanos, intervaloNanos, despachador)));
            }
            for (Future<?> tarea : tareas) {
                tarea.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new RuntimeException("fallo un dispositivo simulado", e.getCause());
        } finally {
            generadores.shutdown();
        }
        return despachador.terminar(parametros.tasaMsgPorSegundo(), ESPERA_FINAL_SEGUNDOS, TimeUnit.SECONDS);
    }

    private void correrDispositivo(GeneradorDispositivo dispositivo, int indice, long mensajesPorDispositivo,
                                    long primerEnvioNanos, long intervaloNanos, Despachador despachador) {
        boolean esTerminal = TipoDispositivo.deducir(dispositivo.meterId()) == TipoDispositivo.TERMINAL_CAMPO;
        InyectorCriticos inyector = new InyectorCriticos(
                esTerminal ? 1.0 : parametros.pctCriticos(),
                parametros.semilla() + 1000 + indice);

        for (long n = 0; n < mensajesPorDispositivo && !Thread.currentThread().isInterrupted(); n++) {
            Despachador.esperarHasta(primerEnvioNanos + n * intervaloNanos);
            Datagrama lectura = inyector.aplicar(dispositivo.siguiente(Instant.now()));
            despachador.enviar(lectura, esTerminal);
        }
    }
}
