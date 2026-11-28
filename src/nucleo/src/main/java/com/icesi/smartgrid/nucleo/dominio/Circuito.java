package com.icesi.smartgrid.nucleo.dominio;

/**
 * Circuito de la red (docs/specs/03-base-de-datos.md, tabla {@code circuito}).
 */
public record Circuito(String id, String nombre, String zona) {

    public Circuito {
        if (id == null || zona == null) {
            throw new IllegalArgumentException("id y zona son obligatorios");
        }
    }
}
