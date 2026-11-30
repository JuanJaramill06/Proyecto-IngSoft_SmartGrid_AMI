package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;

public interface Entrega {

    void publicarLectura(LecturaValidada lectura);

    void entregarCritico(LecturaValidada lectura);

    class Saturado extends RuntimeException {
        public Saturado(String motivo) {
            super(motivo);
        }
    }
}
