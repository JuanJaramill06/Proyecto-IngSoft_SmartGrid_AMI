package com.icesi.smartgrid.simulador;

import java.util.ArrayList;
import java.util.List;

/**
 * Construye los generadores de los tres tipos de dispositivo (RF-19c) a partir de la semilla
 * global (RF-19): cada dispositivo recibe una semilla derivada deterministica de su indice, asi
 * que el conjunto completo es reproducible sin que el orden de creacion importe (AC-05-2).
 *
 * <p>IDs iguales a los del dataset real (los 80 transformadores del piloto): el macromedidor i es
 * el de T-(i), los medidores van de a 8 por transformador y los terminales de campo tambien
 * quedan asociados a un transformador (reportan desde ahi) aunque no midan energia.</p>
 */
public final class FabricaDispositivos {

    private FabricaDispositivos() {
    }

    public static List<GeneradorDispositivo> crear(ParametrosSimulacion parametros) {
        List<GeneradorDispositivo> dispositivos = new ArrayList<>();
        long semillaBase = parametros.semilla();
        int indice = 0;

        for (int m = 0; m < parametros.numMacros(); m++) {
            String transformerId = idTransformador(m);
            String meterId = "MACRO-" + transformerId;
            dispositivos.add(new GeneradorDispositivo(meterId, transformerId, semillaBase + indice));
            indice++;
        }
        for (int i = 0; i < parametros.numMedidores(); i++) {
            // Igual que medidores.csv del dataset: SM-0001..SM-0008 en T-101, SM-0009.. en T-102...
            String transformerId = idTransformador(i / MEDIDORES_POR_TRANSFORMADOR);
            String meterId = "SM-" + String.format("%04d", i + 1);
            dispositivos.add(new GeneradorDispositivo(meterId, transformerId, semillaBase + indice));
            indice++;
        }
        for (int i = 0; i < parametros.numTerminales(); i++) {
            String transformerId = idTransformador(i);
            String meterId = "TERM-" + String.format("%03d", i + 1);
            dispositivos.add(new GeneradorDispositivo(meterId, transformerId, semillaBase + indice));
            indice++;
        }
        return dispositivos;
    }

    /** Red del piloto (transformadores.csv / medidores.csv del dataset). */
    static final int CIRCUITOS = 4;
    static final int TRANSFORMADORES_POR_CIRCUITO = 20;
    static final int MEDIDORES_POR_TRANSFORMADOR = 8;

    /**
     * IDs reales del piloto: T-101..T-120 (MT-01), T-201..T-220 (MT-02), ... T-420. Pasado el
     * transformador 80 vuelve a empezar, asi ningun dispositivo apunta a un transformador que
     * no existe en la topologia (el validador lo rechazaria con 400).
     */
    static String idTransformador(int indiceCeroBasado) {
        int t = indiceCeroBasado % (CIRCUITOS * TRANSFORMADORES_POR_CIRCUITO);
        int circuito = t / TRANSFORMADORES_POR_CIRCUITO + 1;
        int posicion = t % TRANSFORMADORES_POR_CIRCUITO + 1;
        return String.format("T-%d%02d", circuito, posicion);
    }
}
