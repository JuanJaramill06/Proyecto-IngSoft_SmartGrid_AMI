package com.icesi.smartgrid.nucleo.dominio;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Catalogo de codigos de evento (docs/specs/01-contrato-datagrama.md). Es administrable
 * (RF-33, 08-aplicacion): no es un enum fijo, sino un conjunto de codigos activos y un
 * subconjunto de ellos marcado como critico, que el administrador puede cambiar en caliente.
 */
public final class CatalogoEventos {

    public static final String NORMAL = "NORMAL";
    public static final String VOLTAGE_SAG = "VOLTAGE_SAG";
    public static final String OVERLOAD = "OVERLOAD";
    public static final String TAMPER_ALARM = "TAMPER_ALARM";
    public static final String LAST_GASP = "LAST_GASP";

    public static final Set<String> EVENTOS_POR_DEFECTO = Set.of(
            NORMAL, VOLTAGE_SAG, OVERLOAD, TAMPER_ALARM, LAST_GASP);

    public static final Set<String> CRITICOS_POR_DEFECTO = Set.of(
            LAST_GASP, TAMPER_ALARM, OVERLOAD);

    private final Set<String> eventosActivos;
    private final Set<String> criticos;

    private CatalogoEventos(Set<String> eventosActivos, Set<String> criticos) {
        this.eventosActivos = new LinkedHashSet<>(eventosActivos);
        this.criticos = new LinkedHashSet<>(criticos);
    }

    public static CatalogoEventos porDefecto() {
        return new CatalogoEventos(EVENTOS_POR_DEFECTO, CRITICOS_POR_DEFECTO);
    }

    /** RF-33: catalogo administrado (codigos activos y cuales de ellos son criticos). */
    public static CatalogoEventos de(Set<String> eventosActivos, Set<String> criticos) {
        if (eventosActivos == null || criticos == null) {
            throw new IllegalArgumentException("eventosActivos y criticos son obligatorios");
        }
        if (!eventosActivos.containsAll(criticos)) {
            throw new IllegalArgumentException("todo codigo critico debe estar entre los eventos activos");
        }
        return new CatalogoEventos(eventosActivos, criticos);
    }

    public boolean esValido(String eventCode) {
        return eventCode != null && eventosActivos.contains(eventCode);
    }

    public boolean esCritico(String eventCode) {
        return eventCode != null && criticos.contains(eventCode);
    }

    public Set<String> eventosActivos() {
        return Set.copyOf(eventosActivos);
    }

    public Set<String> criticos() {
        return Set.copyOf(criticos);
    }
}
