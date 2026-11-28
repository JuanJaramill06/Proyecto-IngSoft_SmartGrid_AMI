package com.icesi.smartgrid.simulador;

import java.io.IOException;
import java.util.Random;

/**
 * Modo {@code --red-inestable} (RF-19d): antes de cada intento de envio real, con
 * probabilidad {@code pct} decide descartar el intento (lanza {@link IOException}, como si el
 * paquete se hubiera perdido) o retrasarlo (duerme un poco mas). Envuelve al cliente HTTP, asi
 * que el mismo mecanismo de reintentos/backoff que atiende un 503 real atiende estas fallas
 * simuladas.
 */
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

    /** Se llama justo antes de cada intento real de envio. Puede lanzar o dormir el hilo. */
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
