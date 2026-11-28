package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.time.Instant;
import java.util.Random;

/**
 * Genera la secuencia de datagramas de UN dispositivo simulado (nodo de borde SISD,
 * docs/specs/05-simulador.md): cada instancia tiene su propio {@link Random} sembrado, asi
 * que dos corridas con la misma semilla global producen la misma secuencia por dispositivo
 * (AC-05-2), sin que el orden de llegada entre dispositivos (decidido por el pool de hilos)
 * afecte los valores que cada uno emite.
 */
public class GeneradorDispositivo {

    private final String meterId;
    private final String transformerId;
    private final Random aleatorio;
    private double cumulativeKwh;

    public GeneradorDispositivo(String meterId, String transformerId, long semilla) {
        this.meterId = meterId;
        this.transformerId = transformerId;
        this.aleatorio = new Random(semilla);
        // Punto de partida realista (contrato: cumulative_kwh >= 0); cada medidor arranca en
        // un punto distinto de su vida util, igual que en el dataset real.
        this.cumulativeKwh = aleatorio.nextDouble() * 5000;
    }

    public String meterId() {
        return meterId;
    }

    public String transformerId() {
        return transformerId;
    }

    /** RF-17 (rama sintetica): un datagrama NORMAL valido en {@code timestamp}. */
    public Datagrama siguiente(Instant timestamp) {
        // Incremento monotono no decreciente (D-07/D-08 asumen esto salvo anomalia explicita);
        // ~0-2 kWh por intervalo, orden de magnitud de un medidor residencial.
        cumulativeKwh += aleatorio.nextDouble() * 2;
        double voltageRms = 110 + aleatorio.nextDouble() * 20;
        double activePower = aleatorio.nextDouble() * 5;
        return Datagrama.deContrato(meterId, transformerId, timestamp, voltageRms, activePower,
                cumulativeKwh, CatalogoEventos.NORMAL);
    }
}
