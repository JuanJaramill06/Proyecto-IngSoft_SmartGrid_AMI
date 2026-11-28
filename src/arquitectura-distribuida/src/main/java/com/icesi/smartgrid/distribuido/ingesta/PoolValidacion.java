package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Thread Pool (Sesion 28; 13 §7) del receptor: {@code validador-datagramas} con
 * {@code limitador-tasa} (Deployment.pdf). Participantes:
 * <ul>
 *   <li>{@code Executor} (execute) y {@code ThreadPool} = un {@link ThreadPoolExecutor} FIJO;</li>
 *   <li>{@code Runnable} = cada peticion (Proxy -> validar -> entregar);</li>
 *   <li>{@code Worker} = los hilos {@code validador-datagramas-N}.</li>
 * </ul>
 * Cola FIFO acotada ({@code capacidadCola}, 1.000 por defecto). Politica de rechazo: con la cola
 * llena se responde <b>503</b> de inmediato, en vez de encolar sin limite y acumular latencia
 * (contrapresion, QAW-1). Los hilos son fijos: no crecen con la rafaga (AC-13-7).
 *
 * <p>Las peticiones llegan por ICE con despacho asincrono ({@link ReceptorIce}): el hilo de ICE
 * solo entrega la peticion aqui y queda libre, asi que la cola de este pool (y no una cola
 * interna de ICE sin limite) es la que decide el rechazo.</p>
 */
public class PoolValidacion implements AutoCloseable {

    public static final int HILOS_POR_DEFECTO = 4;
    public static final int COLA_POR_DEFECTO = 1000;

    private final Ingesta siguiente;
    private final ThreadPoolExecutor pool;
    private final AtomicLong rechazados = new AtomicLong();

    public PoolValidacion(Ingesta siguiente, int hilos, int capacidadCola) {
        if (hilos <= 0 || capacidadCola <= 0) {
            throw new IllegalArgumentException("hilos y capacidadCola deben ser positivos");
        }
        this.siguiente = siguiente;
        AtomicInteger numero = new AtomicInteger();
        this.pool = new ThreadPoolExecutor(hilos, hilos, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(capacidadCola),
                r -> {
                    Thread hilo = new Thread(r, "validador-datagramas-" + numero.incrementAndGet());
                    hilo.setDaemon(true);
                    return hilo;
                },
                new ThreadPoolExecutor.AbortPolicy());
        this.pool.prestartAllCoreThreads();
    }

    public CompletableFuture<Respuesta> enviarDatagrama(String clave, Datagrama datagrama) {
        return ejecutar(() -> siguiente.enviarDatagrama(clave, datagrama));
    }

    public CompletableFuture<Respuesta> enviarEvento(String clave, Datagrama evento, String origen, String descripcion) {
        return ejecutar(() -> siguiente.enviarEvento(clave, evento, origen, descripcion));
    }

    private CompletableFuture<Respuesta> ejecutar(Supplier<Respuesta> trabajo) {
        try {
            return CompletableFuture.supplyAsync(trabajo, pool);
        } catch (RejectedExecutionException colaLlena) {
            rechazados.incrementAndGet();
            return CompletableFuture.completedFuture(
                    new Respuesta(503, false, false, new String[]{"receptor saturado, reintente"}));
        }
    }

    public long rechazados() {
        return rechazados.get();
    }

    public int hilos() {
        return pool.getPoolSize();
    }

    public int enCola() {
        return pool.getQueue().size();
    }

    @Override
    public void close() {
        pool.shutdown();
    }
}
