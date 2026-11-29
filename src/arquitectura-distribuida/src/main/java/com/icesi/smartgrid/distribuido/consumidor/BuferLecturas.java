package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Producer-Consumer (Sesion 28; 13 §8) del consumidor-datagramas. Participantes:
 * <ul>
 *   <li>{@code Producer} = {@link #producir} — lo llama {@code extractor-datagrama}, el callback
 *       del suscriptor de IceStorm;</li>
 *   <li>{@code Queue} = una {@link ArrayBlockingQueue} ACOTADA;</li>
 *   <li>{@code Consumer} = los hilos {@code escritor-lotes} (un Thread Pool fijo, 13 §7) que
 *       sacan hasta {@value #TAMANO_LOTE} lecturas y las escriben juntas.</li>
 * </ul>
 * Suspension pasiva: con la cola llena el productor ESPERA (contrapresion hacia IceStorm, que
 * acumula en la cola de ese suscriptor); con la cola vacia los escritores DUERMEN en
 * {@code take()} sin consumir CPU (AC-13-8).
 *
 * <p>Si un lote falla, se reintenta lectura por lectura: las buenas se guardan y cada una que
 * siga fallando va a la dead-letter ({@code lectura_descartada} en PostgreSQL) sin frenar al
 * resto (AC-13-5).
 * Lo que esta en la cola al caerse el proceso se pierde: es la politica At-Most-Once de NORMAL
 * (D-18), el compromiso medido en E4.</p>
 */
public class BuferLecturas implements AutoCloseable {

    /** RF-06: lote maximo de insercion. */
    public static final int TAMANO_LOTE = 500;

    private static final int REINTENTOS_DE_CONEXION = 2;
    private static final long ESPERA_ENTRE_REINTENTOS_MS = 500;

    /** Destino de lo que no se pudo guardar (dead-letter). */
    @FunctionalInterface
    public interface DeadLetter {
        void enviar(LecturaValidada lectura, String motivo);
    }

    private static final System.Logger LOG = System.getLogger(BuferLecturas.class.getName());

    private final BlockingQueue<LecturaValidada> cola;
    private final PersistenciaConsumidor persistencia;
    private final DeadLetter deadLetter;
    private final ExecutorService escritores;
    private final AtomicLong guardadas = new AtomicLong();
    private final AtomicLong aDeadLetter = new AtomicLong();
    private volatile boolean activo = true;

    public BuferLecturas(PersistenciaConsumidor persistencia, DeadLetter deadLetter, int capacidad, int hilosEscritores) {
        this.cola = new ArrayBlockingQueue<>(capacidad);
        this.persistencia = persistencia;
        this.deadLetter = deadLetter;
        AtomicInteger numero = new AtomicInteger();
        this.escritores = Executors.newFixedThreadPool(hilosEscritores, r -> {
            Thread hilo = new Thread(r, "escritor-lotes-" + numero.incrementAndGet());
            hilo.setDaemon(true);
            return hilo;
        });
        for (int i = 0; i < hilosEscritores; i++) {
            escritores.execute(this::escribirMientrasHaya);
        }
    }

    /** Producer: espera si la cola esta llena (no se descarta nada aqui). */
    public void producir(LecturaValidada lectura) throws InterruptedException {
        cola.put(lectura);
    }

    /** Consumer: duerme en take(); al despertar arma un lote de hasta 500 y lo escribe. */
    private void escribirMientrasHaya() {
        List<LecturaValidada> lote = new ArrayList<>(TAMANO_LOTE);
        while (activo) {
            try {
                LecturaValidada primera = cola.poll(1, TimeUnit.SECONDS);
                if (primera == null) {
                    continue;
                }
                lote.add(primera);
                cola.drainTo(lote, TAMANO_LOTE - 1);
                escribir(lote);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } finally {
                lote.clear();
            }
        }
    }

    private void escribir(List<LecturaValidada> lote) {
        RuntimeException falla = intentarGuardar(lote);
        if (falla == null) {
            return;
        }
        if (esFalloDeConexion(falla)) {
            // Un corte de PostgreSQL afecta a TODO el lote por igual, no son "filas malas": si
            // se reintenta de a una igual, las 500 fallan y las 500 van a la dead-letter aunque
            // los datos esten perfectos. Un par de reintentos CORTOS con espera, al lote
            // completo, le dan tiempo a una caida momentanea antes de rendirse fila por fila.
            for (int intento = 0; intento < REINTENTOS_DE_CONEXION && falla != null && esFalloDeConexion(falla); intento++) {
                dormir(ESPERA_ENTRE_REINTENTOS_MS);
                falla = intentarGuardar(lote);
            }
            if (falla == null) {
                return;
            }
        }
        // Una mala no tumba a las buenas: de a una, y las que fallen a la dead-letter.
        for (LecturaValidada l : lote) {
            try {
                persistencia.guardarLote(List.of(l));
                guardadas.incrementAndGet();
            } catch (RuntimeException mala) {
                aDeadLetter.incrementAndGet();
                try {
                    deadLetter.enviar(l, mala.getMessage());
                } catch (RuntimeException sinDlq) {
                    LOG.log(System.Logger.Level.WARNING, "lectura descartada sin dead-letter: {0}", sinDlq.getMessage());
                }
            }
        }
    }

    /** @return la excepcion si fallo, o {@code null} si el lote completo quedo guardado. */
    private RuntimeException intentarGuardar(List<LecturaValidada> lote) {
        try {
            persistencia.guardarLote(lote);
            guardadas.addAndGet(lote.size());
            return null;
        } catch (RuntimeException falla) {
            return falla;
        }
    }

    /** SQLSTATE clase 08 (connection exception): la base no respondio, no un dato invalido. */
    static boolean esFalloDeConexion(Throwable e) {
        for (Throwable actual = e; actual != null; actual = actual.getCause()) {
            if (actual instanceof java.sql.SQLException sql && sql.getSQLState() != null
                    && sql.getSQLState().startsWith("08")) {
                return true;
            }
        }
        return false;
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public int enCola() {
        return cola.size();
    }

    public long guardadas() {
        return guardadas.get();
    }

    public long enviadasADeadLetter() {
        return aDeadLetter.get();
    }

    /**
     * Apagado limpio: deja de aceptar iteraciones nuevas, espera a que los escritores terminen
     * el lote en curso y despues escribe aqui mismo lo que haya quedado sin recoger en la cola
     * (antes se perdia sin mas: "At-Most-Once" es la politica para una caida del proceso, no
     * para un apagado ordenado que sí puede vaciarla primero).
     */
    @Override
    public void close() {
        activo = false;
        escritores.shutdown();
        try {
            escritores.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        List<LecturaValidada> restante = new ArrayList<>();
        cola.drainTo(restante);
        if (!restante.isEmpty()) {
            LOG.log(System.Logger.Level.WARNING, "cerrando con {0} lecturas en cola: se escriben antes de salir",
                    restante.size());
            for (int desde = 0; desde < restante.size(); desde += TAMANO_LOTE) {
                escribir(restante.subList(desde, Math.min(desde + TAMANO_LOTE, restante.size())));
            }
        }
    }
}
