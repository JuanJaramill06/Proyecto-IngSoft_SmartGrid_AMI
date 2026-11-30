package com.icesi.smartgrid.simulador;

import java.util.ArrayList;
import java.util.List;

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

    static final int CIRCUITOS = 4;
    static final int TRANSFORMADORES_POR_CIRCUITO = 20;
    static final int MEDIDORES_POR_TRANSFORMADOR = 8;

    static String idTransformador(int indiceCeroBasado) {
        int t = indiceCeroBasado % (CIRCUITOS * TRANSFORMADORES_POR_CIRCUITO);
        int circuito = t / TRANSFORMADORES_POR_CIRCUITO + 1;
        int posicion = t % TRANSFORMADORES_POR_CIRCUITO + 1;
        return String.format("T-%d%02d", circuito, posicion);
    }
}
