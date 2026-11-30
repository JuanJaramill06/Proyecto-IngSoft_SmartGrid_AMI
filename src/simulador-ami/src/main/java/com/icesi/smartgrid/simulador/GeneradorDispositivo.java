package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.time.Instant;
import java.util.Random;

public class GeneradorDispositivo {

    private final String meterId;
    private final String transformerId;
    private final Random aleatorio;
    private double cumulativeKwh;

    public GeneradorDispositivo(String meterId, String transformerId, long semilla) {
        this.meterId = meterId;
        this.transformerId = transformerId;
        this.aleatorio = new Random(semilla);
        this.cumulativeKwh = aleatorio.nextDouble() * 5000;
    }

    public String meterId() {
        return meterId;
    }

    public String transformerId() {
        return transformerId;
    }

    public Datagrama siguiente(Instant timestamp) {
        cumulativeKwh += aleatorio.nextDouble() * 2;
        double voltageRms = 110 + aleatorio.nextDouble() * 20;
        double activePower = aleatorio.nextDouble() * 5;
        return Datagrama.deContrato(meterId, transformerId, timestamp, voltageRms, activePower,
                cumulativeKwh, CatalogoEventos.NORMAL);
    }
}
