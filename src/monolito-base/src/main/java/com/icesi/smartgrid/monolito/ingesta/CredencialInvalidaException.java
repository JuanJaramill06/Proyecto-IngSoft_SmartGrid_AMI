package com.icesi.smartgrid.monolito.ingesta;

/** Clave de dispositivo ausente o invalida (spec 08): se responde 401, el Original no se ejecuta. */
public class CredencialInvalidaException extends RuntimeException {

    public CredencialInvalidaException(String mensaje) {
        super(mensaje);
    }
}
