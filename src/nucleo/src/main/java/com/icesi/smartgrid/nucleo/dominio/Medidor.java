package com.icesi.smartgrid.nucleo.dominio;

/**
 * Medidor de la red (docs/specs/03-base-de-datos.md, tabla {@code medidor}).
 * {@code id} es el {@code meter_id} del contrato R12; {@code esMacro} distingue al
 * macromedidor del transformador (unico que puede emitir {@code OVERLOAD}).
 */
public record Medidor(String id, String transformerId, boolean esMacro) {

    public Medidor {
        if (id == null || transformerId == null) {
            throw new IllegalArgumentException("id y transformerId son obligatorios");
        }
    }
}
