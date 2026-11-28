package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturas;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.Current;

import java.util.concurrent.atomic.AtomicLong;

/**
 * {@code extractor-datagrama} (Deployment.pdf): el suscriptor de IceStorm del topico
 * {@code topic.lecturas}. En Asynchronous Queuing (13 §5) es el {@code IMessageConsumer}; en
 * Producer-Consumer (13 §8) es el {@code Producer} que llena el {@link BuferLecturas}.
 *
 * <p><b>Reparto entre replicas.</b> IceStorm es publicar/suscribir: TODAS las replicas del
 * consumidor reciben TODAS las lecturas. Para repartir el trabajo sin escribir dos veces, cada
 * replica procesa solo los medidores que le tocan: {@code hash(meter_id) mod total == indice}.
 * Mismo medidor, siempre la misma replica: el orden por medidor se conserva.</p>
 *
 * <p>Si el bufer esta lleno, esta llamada espera: el hilo de despacho de ICE queda ocupado e
 * IceStorm acumula en la cola de este suscriptor (contrapresion).</p>
 */
public class ExtractorDatagrama implements ConsumidorLecturas {

    /** Lo que necesita del Producer-Consumer (en produccion, {@link BuferLecturas#producir}). */
    @FunctionalInterface
    public interface Cola {
        void producir(LecturaValidada lectura) throws InterruptedException;
    }

    private final Cola cola;
    private final int indice;
    private final int total;
    private final AtomicLong recibidas = new AtomicLong();
    private final AtomicLong propias = new AtomicLong();

    public ExtractorDatagrama(Cola cola, int indice, int total) {
        if (total <= 0 || indice < 0 || indice >= total) {
            throw new IllegalArgumentException("indice debe estar en [0, total): " + indice + " de " + total);
        }
        this.cola = cola;
        this.indice = indice;
        this.total = total;
    }

    /** Si esta replica debe procesar este medidor. */
    public boolean esMio(String meterId) {
        return Math.floorMod(meterId.hashCode(), total) == indice;
    }

    @Override
    public void lectura(LecturaValidada lectura, Current actual) {
        recibidas.incrementAndGet();
        if (!esMio(lectura.datagrama.meterId)) {
            return;
        }
        propias.incrementAndGet();
        try {
            cola.producir(lectura);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public long recibidas() {
        return recibidas.get();
    }

    public long propias() {
        return propias.get();
    }
}
