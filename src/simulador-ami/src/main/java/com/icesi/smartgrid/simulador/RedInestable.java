package com.icesi.smartgrid.simulador;

import java.io.IOException;
import java.util.Random;

public class RedInestable {

    private final double pct;
    private final Random aleatorio;
    private final long retrasoMaximoMs;

    public RedInestable(double pct, long semilla, long retrasoMaximoMs) {
        if (pct < 0 || pct > 1) {
            throw new IllegalArgumentException("pct debe estar en [0,1]");
        }
        this.pct = pct;
        this.aleatorio = new Random(semilla);
        this.retrasoMaximoMs = retrasoMaximoMs;
    }

    public void antesDeEnviar() throws IOException {
        if (pct <= 0 || aleatorio.nextDouble() >= pct) {
            return;
        }
        if (aleatorio.nextBoolean()) {
            throw new IOException("red-inestable: paquete descartado");
        }
        try {
            Thread.sleep(1 + aleatorio.nextLong(Math.max(1, retrasoMaximoMs)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("red-inestable: retraso interrumpido", e);
        }
    }
}
