package com.icesi.smartgrid.nucleo.dominio;

/**
 * Transformador de la red (docs/specs/03-base-de-datos.md, tabla {@code transformador}).
 * {@code id} es el {@code transformer_id} del contrato R12 (patron {@code T-\d{3}}).
 */
public record Transformador(String id, String nombre, String circuitoId, double lat, double lon, String zona) {

    public Transformador {
        if (id == null || circuitoId == null || zona == null) {
            throw new IllegalArgumentException("id, circuitoId y zona son obligatorios");
        }
    }
}
