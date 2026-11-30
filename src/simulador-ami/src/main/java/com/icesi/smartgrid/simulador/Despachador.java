package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

public class Despachador {

    private final Emisor emisor;
    private final EscritorMetricas escritor;
    private final ExecutorService envios;
    private final AtomicLong enviados = new AtomicLong();
    private final AtomicLong exitosos = new AtomicLong();
    private final AtomicLong rechazados = new AtomicLong();
    private final AtomicLong primerArranqueNanos = new AtomicLong(Long.MAX_VALUE);
    private final AtomicLong ultimoArranqueNanos = new AtomicLong(Long.MIN_VALUE);

    public Despachador(Emisor emisor, EscritorMetricas escritor, int concurrencia) {
        if (concurrencia <= 0) {
            throw new IllegalArgumentException("la concurrencia debe ser mayor que 0");
        }
        this.emisor = emisor;
        this.escritor = escritor;
        this.envios = Executors.newFixedThreadPool(concurrencia, r -> {
            Thread hilo = new Thread(r, "envio");
            hilo.setDaemon(true);
            return hilo;
        });
    }

    public static void esperarHasta(long instanteNanos) {
        long falta;
        while ((falta = instanteNanos - System.nanoTime()) > 0) {
            LockSupport.parkNanos(falta);
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
        }
    }

    public void enviar(Datagrama datagrama, boolean comoEventoDeCampo) {
        envios.execute(() -> {
            long arranque = System.nanoTime();
            primerArranqueNanos.accumulateAndGet(arranque, Math::min);
            ultimoArranqueNanos.accumulateAndGet(arranque, Math::max);
            ResultadoEnvio resultado = comoEventoDeCampo
                    ? emisor.enviarEventoCampo(datagrama, "TERMINAL", null)
                    : emisor.enviarDatagrama(datagrama);
            escritor.registrar(resultado);
            enviados.incrementAndGet();
            (resultado.exito() ? exitosos : rechazados).incrementAndGet();
        });
    }

    public ReporteCorrida terminar(double tasaPedida, long esperaMaxima, TimeUnit unidad) {
        envios.shutdown();
        try {
            if (!envios.awaitTermination(esperaMaxima, unidad)) {
                envios.shutdownNow();
            }
        } catch (InterruptedException e) {
            envios.shutdownNow();
            Thread.currentThread().interrupt();
        }
        long total = enviados.get();
        double tasaReal = tasaReal(total, tasaPedida);
        return new ReporteCorrida(tasaPedida, tasaReal, ProgramadorTasa.dentroDeTolerancia(tasaPedida, tasaReal),
                total, exitosos.get(), rechazados.get());
    }

    private double tasaReal(long total, double tasaPedida) {
        if (total == 0) {
            return 0;
        }
        long tramo = ultimoArranqueNanos.get() - primerArranqueNanos.get();
        return ProgramadorTasa.tasaReal(total, tramo + ProgramadorTasa.intervaloNanos(tasaPedida));
    }
}
