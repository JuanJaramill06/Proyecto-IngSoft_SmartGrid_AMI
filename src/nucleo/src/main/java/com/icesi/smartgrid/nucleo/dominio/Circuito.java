package com.icesi.smartgrid.nucleo.dominio;

public record Circuito(String id, String nombre, String zona) {

    public Circuito {
        if (id == null || zona == null) {
            throw new IllegalArgumentException("id y zona son obligatorios");
        }
    }
}
