package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;

public class EntregaReceptor implements Entrega {

    private final EntregaIceStorm lecturas;
    private final EmisorConfiable criticos;

    public EntregaReceptor(EntregaIceStorm lecturas, EmisorConfiable criticos) {
        this.lecturas = lecturas;
        this.criticos = criticos;
    }

    @Override
    public void publicarLectura(LecturaValidada lectura) {
        lecturas.publicarLectura(lectura);
    }

    @Override
    public void entregarCritico(LecturaValidada lectura) {
        criticos.entregar(lectura);
    }
}
