package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturas;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.Current;

import java.util.concurrent.atomic.AtomicLong;

public class ExtractorDatagrama implements ConsumidorLecturas {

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
