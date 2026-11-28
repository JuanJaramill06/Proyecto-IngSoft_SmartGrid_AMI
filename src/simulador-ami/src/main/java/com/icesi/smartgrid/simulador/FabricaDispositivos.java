package com.icesi.smartgrid.simulador;

import java.util.ArrayList;
import java.util.List;

/**
 * Construye los generadores de los tres tipos de dispositivo (RF-19c) a partir de la semilla
 * global (RF-19): cada dispositivo recibe una semilla derivada deterministica de su indice, asi
 * que el conjunto completo es reproducible sin que el orden de creacion importe (AC-05-2).
 *
 * <p>Cada macromedidor es el "T-NNN" de un transformador distinto; los medidores (Smart Meters)
 * se reparten entre esos transformadores en round-robin, y los terminales de campo tambien
 * quedan asociados a un transformador (reportan desde ahi) aunque no midan energia.</p>
 */
public final class FabricaDispositivos {

    private FabricaDispositivos() {
    }

    public static List<GeneradorDispositivo> crear(ParametrosSimulacion parametros) {
        List<GeneradorDispositivo> dispositivos = new ArrayList<>();
        int totalTransformadores = Math.max(1, parametros.numMacros());
        long semillaBase = parametros.semilla();
        int indice = 0;

        for (int m = 0; m < parametros.numMacros(); m++) {
            String transformerId = idTransformador(m);
            String meterId = "MACRO-T-" + transformerId.substring(2);
            dispositivos.add(new GeneradorDispositivo(meterId, transformerId, semillaBase + indice));
            indice++;
        }
        for (int i = 0; i < parametros.numMedidores(); i++) {
            String transformerId = idTransformador(i % totalTransformadores);
            String meterId = "SM-" + String.format("%04d", i + 1);
            dispositivos.add(new GeneradorDispositivo(meterId, transformerId, semillaBase + indice));
            indice++;
        }
        for (int i = 0; i < parametros.numTerminales(); i++) {
            String transformerId = idTransformador(i % totalTransformadores);
            String meterId = "TERM-" + String.format("%03d", i + 1);
            dispositivos.add(new GeneradorDispositivo(meterId, transformerId, semillaBase + indice));
            indice++;
        }
        return dispositivos;
    }

    private static String idTransformador(int indiceCeroBasado) {
        return "T-" + (101 + indiceCeroBasado);
    }
}
