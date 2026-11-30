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

public class EmisorConfiable implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(EmisorConfiable.class.getName());

    static final int LOTE_REINTENTO = 500;

    @FunctionalInterface
    public interface Destino {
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

    public void entregar(LecturaValidada lectura) {
        Optional<Long> id;
        try {
            id = outbox.guardar(lectura);
        } catch (ErrorPersistencia e) {
            throw new Entrega.Saturado("no se pudo guardar el critico en el outbox");
        }
        id.ifPresent(nuevo -> intentar(nuevo, lectura));
    }

    public int reintentarPendientes() {
        int ok = 0;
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
            return Resultado.FALLO;
        }
        confirmados.incrementAndGet();
        return Resultado.CONFIRMADO;
    }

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
