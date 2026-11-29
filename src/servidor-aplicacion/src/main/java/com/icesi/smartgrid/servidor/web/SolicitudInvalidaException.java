package com.icesi.smartgrid.servidor.web;

import java.util.List;

/** Peticion invalida: se responde 400 con todos los motivos ({@link ManejadorErrores}). */
public class SolicitudInvalidaException extends RuntimeException {

    private final List<String> motivos;

    public SolicitudInvalidaException(List<String> motivos) {
        super("solicitud invalida: " + String.join("; ", motivos));
        this.motivos = List.copyOf(motivos);
    }

    public List<String> motivos() {
        return motivos;
    }
}
