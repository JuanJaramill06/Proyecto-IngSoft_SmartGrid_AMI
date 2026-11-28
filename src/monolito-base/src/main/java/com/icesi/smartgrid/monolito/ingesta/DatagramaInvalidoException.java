package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.web.SolicitudInvalidaException;

import java.util.List;

/** RF-01 / CUC "Descartar datagrama invalido": se responde 400 con todos los motivos. */
public class DatagramaInvalidoException extends SolicitudInvalidaException {

    public DatagramaInvalidoException(List<String> motivos) {
        super(motivos);
    }
}
