package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorCriticosPrx;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.distribuido.ingesta.RepositorioOutbox.Pendiente;
import com.icesi.smartgrid.nucleo.persistencia.ErrorPersistencia;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reliable Messaging (Sesion 27, Erl/EIP; 13 §6), participante {@code ReliableMessagingSource}:
 * el {@code emisor-confiable} del receptor-datagramas (nombre del Deployment.pdf). Politica
 * (D-18): CRITICO = Exactly-Once en efecto (At-Least-Once aqui + deduplicacion en el destino).
 *
 * <p>Secuencia de 13 §6, lado emisor:</p>
 * <ol>
 *   <li>guardar el critico en {@code outbox_critico} ANTES de enviarlo; si ya estaba (el
 *       dispositivo reintento), no se crea otro;</li>
 *   <li>invocar {@code enviarCritico} TWOWAY al consumidor (localizado por IceGrid);</li>
 *   <li>(el destino deduplica en {@code inbox_critico});</li>
 *   <li>si vuelve sin excepcion, marcar CONFIRMADO;</li>
 *   <li>si falla o vence el tiempo, queda PENDIENTE y el reintento periodico lo reenvia.</li>
 * </ol>
 * <p>Desde el paso 1 el critico ya esta en disco: el receptor responde 202 aunque el consumidor
 * este caido (AC-07-2). Solo si no se puede guardar (base caida) responde 503 y el dispositivo
 * reintenta (primer salto, RF-19d).</p>
 */
public class EmisorConfiable implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(EmisorConfiable.class.getName());

    /** Cuantos pendientes se reenvian por ronda. */
    static final int LOTE_REINTENTO = 500;

    /** Destino de los criticos; en produccion, el proxy ICE del consumidor. */
    @FunctionalInterface
    public interface Destino {
        /** Vuelve normal si el consumidor lo acepto; lanza si no (caido, tiempo vencido). */
        void enviarCritico(LecturaValidada lectura);

        static Destino porIce(ConsumidorCriticosPrx consumidor) {
            return consumidor::enviarCritico;
        }
    }

    private final RepositorioOutbox outbox;
    private final Destino destino;
    private final ScheduledExecutorService reintentos;
    private final AtomicLong confirmados = new AtomicLong();
    private final AtomicLong fallidos = new AtomicLong();

    public EmisorConfiable(RepositorioOutbox outbox, Destino destino) {
        this.outbox = outbox;
        this.destino = destino;
        this.reintentos = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread hilo = new Thread(r, "emisor-confiable-reintentos");
            hilo.setDaemon(true);
            return hilo;
        });
    }

    /** Arranca el reintento periodico de pendientes (paso 5). */
    public EmisorConfiable reintentarCada(long periodo, TimeUnit unidad) {
        reintentos.scheduleWithFixedDelay(() -> {
            try {
                reintentarPendientes();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "ronda de reintentos fallida: {0}", e.getMessage());
            }
        }, periodo, periodo, unidad);
        return this;
    }

    /** Purga lo CONFIRMADO con mas de {@code retencion} de antiguedad: la tabla no crece sin fin. */
    public EmisorConfiable purgarConfirmadosCada(long periodo, TimeUnit unidad, Duration retencion) {
        reintentos.scheduleWithFixedDelay(() -> {
            try {
                outbox.purgarConfirmados(Instant.now().minus(retencion));
            } catch (ErrorPersistencia e) {
                LOG.log(System.Logger.Level.WARNING, "purga del outbox fallida: {0}", e.getMessage());
            }
        }, periodo, periodo, unidad);
        return this;
    }

    /**
     * Pasos 1 a 5 para un critico nuevo.
     *
     * @throws Entrega.Saturado si no se pudo guardar en el outbox (el receptor responde 503)
     */
    public void entregar(LecturaValidada lectura) {
        Optional<Long> id;
        try {
            id = outbox.guardar(lectura);
        } catch (ErrorPersistencia e) {
            throw new Entrega.Saturado("no se pudo guardar el critico en el outbox");
        }
        // Repetido: ya esta en el outbox y el reintento periodico se encarga si sigue pendiente.
        id.ifPresent(nuevo -> intentar(nuevo, lectura));
    }

    /**
     * Reenvia lo pendiente; devuelve cuantos quedaron confirmados en esta ronda.
     *
     * <p>Si el consumidor no responde (caido o inalcanzable), el PRIMER fallo de conexion corta
     * la ronda: antes se intentaban los 500 pendientes uno por uno, cada uno esperando hasta el
     * timeout de invocacion (2 s por defecto) sin ninguna esperanza de exito, una ronda podia
     * tardar mas de 15 minutos. El resto sigue PENDIENTE para la proxima ronda.</p>
     */
    public int reintentarPendientes() {
        int ok = 0;
        // reclamarPendientes ya marca el intento (FOR UPDATE SKIP LOCKED): si otro receptor
        // reclama al mismo tiempo, se reparten filas distintas en vez de reenviar las mismas.
        for (Pendiente p : outbox.reclamarPendientes(LOTE_REINTENTO)) {
            Resultado resultado = intentar(p.id(), p.lectura());
            if (resultado == Resultado.CONFIRMADO) {
                ok++;
            } else if (resultado == Resultado.FALLO_DE_CONEXION) {
                LOG.log(System.Logger.Level.WARNING, "ronda de reintentos cortada: el consumidor no responde");
                break;
            }
        }
        return ok;
    }

    private enum Resultado { CONFIRMADO, FALLO, FALLO_DE_CONEXION }

    private Resultado intentar(long id, LecturaValidada lectura) {
        try {
            destino.enviarCritico(lectura);
        } catch (RuntimeException destinoNoDisponible) {
            fallidos.incrementAndGet();
            return esFalloDeConexion(destinoNoDisponible) ? Resultado.FALLO_DE_CONEXION : Resultado.FALLO;
        }
        try {
            outbox.confirmar(id);
        } catch (ErrorPersistencia sinMarcar) {
            // El consumidor ya lo tiene; si se reenvia, su inbox lo deduplica (Exactly-Once en efecto).
            return Resultado.FALLO;
        }
        confirmados.incrementAndGet();
        return Resultado.CONFIRMADO;
    }

    /**
     * Distingue un consumidor caido/inalcanzable (cortar la ronda) de un fallo propio de ESE
     * critico (seguir con el resto): solo las excepciones de conectividad/tiempo de ICE cortan.
     */
    private static boolean esFalloDeConexion(RuntimeException e) {
        return e instanceof com.zeroc.Ice.ConnectFailedException
                || e instanceof com.zeroc.Ice.TimeoutException
                || e instanceof com.zeroc.Ice.NoEndpointException;
    }

    public long confirmados() {
        return confirmados.get();
    }

    public long fallidos() {
        return fallidos.get();
    }

    @Override
    public void close() {
        reintentos.shutdownNow();
    }
}
