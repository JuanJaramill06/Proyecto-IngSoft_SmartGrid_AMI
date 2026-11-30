package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.web.SolicitudInvalidaException;

import java.util.List;

public class DatagramaInvalidoException extends SolicitudInvalidaException {

    public DatagramaInvalidoException(List<String> motivos) {
        super(motivos);
    }
}
