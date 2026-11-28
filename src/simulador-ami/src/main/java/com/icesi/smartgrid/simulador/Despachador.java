package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Separa CUANDO se envia de CUANTO tarda el envio (RF-14/RF-15, AC-05-1).
 *
 * <p>Antes, cada dispositivo enviaba de forma sincrona y despues dormia el intervalo
 * completo: el tiempo de respuesta del servidor se sumaba al intervalo y la tasa real caia
 * (-7 % a 24 msg/s, -46 % en la rafaga de 2.500 dg/s). Ahora:</p>
 * <ul>
 *   <li>quien genera (un hilo por dispositivo, o el lector del dataset) espera hasta un
 *       instante FIJO ({@link #esperarHasta}), calculado desde el inicio de la corrida, asi
 *       los retrasos no se acumulan;</li>
 *   <li>el envio HTTP (con sus reintentos) corre en un pool de {@code concurrencia} hilos: una
 *       respuesta lenta no frena al generador. Es un generador de carga de lazo abierto: la
 *       carga ofrecida no baja porque el sistema bajo prueba se ponga lento.</li>
 * </ul>
 * <p>La tasa real se mide con el instante en que cada envio arranco de verdad.</p>
 */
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

    /** Espera (sin consumir CPU) hasta el instante {@code nanoTime} indicado. */
    public static void esperarHasta(long instanteNanos) {
        long falta;
        while ((falta = instanteNanos - System.nanoTime()) > 0) {
            LockSupport.parkNanos(falta);
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
        }
    }

    /** Encola un envio; vuelve de inmediato. {@code comoEventoDeCampo}: va a /api/eventos. */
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

    /**
     * Espera a que terminen los envios pendientes y arma el reporte.
     *
     * @param esperaMaxima tope para los envios que quedaron en cola (p. ej. servidor caido)
     */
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

    /**
     * n envios que arrancan cada 1/tasa ocupan n intervalos: el tramo entre el primer y el
     * ultimo arranque mas un intervalo.
     */
    private double tasaReal(long total, double tasaPedida) {
        if (total == 0) {
            return 0;
        }
        long tramo = ultimoArranqueNanos.get() - primerArranqueNanos.get();
        return ProgramadorTasa.tasaReal(total, tramo + ProgramadorTasa.intervaloNanos(tasaPedida));
    }
}
