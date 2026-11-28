package com.icesi.smartgrid.monolito.ingesta;

import java.util.List;

/** RF-01 / CUC "Descartar datagrama invalido": se responde 400 con todos los motivos. */
public class DatagramaInvalidoException extends RuntimeException {

    private final List<String> motivos;

    public DatagramaInvalidoException(List<String> motivos) {
        super("datagrama invalido: " + String.join("; ", motivos));
        this.motivos = List.copyOf(motivos);
    }

    public List<String> motivos() {
        return motivos;
    }
}
