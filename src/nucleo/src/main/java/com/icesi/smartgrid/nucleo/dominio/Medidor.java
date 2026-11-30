package com.icesi.smartgrid.nucleo.dominio;

public record Medidor(String id, String transformerId, boolean esMacro) {

    public Medidor {
        if (id == null || transformerId == null) {
            throw new IllegalArgumentException("id y transformerId son obligatorios");
        }
    }
}
