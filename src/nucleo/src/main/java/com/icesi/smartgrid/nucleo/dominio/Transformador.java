package com.icesi.smartgrid.nucleo.dominio;

public record Transformador(String id, String nombre, String circuitoId, double lat, double lon, String zona) {

    public Transformador {
        if (id == null || circuitoId == null || zona == null) {
            throw new IllegalArgumentException("id, circuitoId y zona son obligatorios");
        }
    }
}
