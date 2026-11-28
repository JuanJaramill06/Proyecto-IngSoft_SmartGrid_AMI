package com.icesi.smartgrid.nucleo.dominio;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Topologia de la red cargada en memoria desde la base de datos (CUC "Cargar listado red",
 * RF-09 en docs/specs/03-base-de-datos.md). Sin acceso a BD por mensaje (RF-01b): se construye
 * una vez al arrancar y se consulta en memoria por cada datagrama.
 */
public final class TopologiaEnMemoria implements Topologia {

    private final Map<String, Circuito> circuitosPorId;
    private final Map<String, Transformador> transformadoresPorId;
    private final Map<String, Medidor> medidoresPorId;

    public TopologiaEnMemoria(Collection<Circuito> circuitos, Collection<Transformador> transformadores,
                               Collection<Medidor> medidores) {
        if (circuitos == null || transformadores == null || medidores == null) {
            throw new IllegalArgumentException("circuitos, transformadores y medidores son obligatorios");
        }
        this.circuitosPorId = indexarPor(circuitos, Circuito::id);
        this.transformadoresPorId = indexarPor(transformadores, Transformador::id);
        this.medidoresPorId = indexarPor(medidores, Medidor::id);
    }

    private static <T> Map<String, T> indexarPor(Collection<T> elementos, java.util.function.Function<T, String> clave) {
        Map<String, T> indice = new LinkedHashMap<>();
        for (T elemento : elementos) {
            indice.put(clave.apply(elemento), elemento);
        }
        return indice;
    }

    public static TopologiaEnMemoria vacia() {
        return new TopologiaEnMemoria(java.util.List.of(), java.util.List.of(), java.util.List.of());
    }

    @Override
    public boolean existeTransformador(String transformerId) {
        return transformadoresPorId.containsKey(transformerId);
    }

    public Optional<Transformador> transformador(String transformerId) {
        return Optional.ofNullable(transformadoresPorId.get(transformerId));
    }

    public Optional<Circuito> circuito(String circuitoId) {
        return Optional.ofNullable(circuitosPorId.get(circuitoId));
    }

    public Optional<Medidor> medidor(String meterId) {
        return Optional.ofNullable(medidoresPorId.get(meterId));
    }

    /** RF-01b: circuito al que pertenece un transformador, para enriquecer el datagrama. */
    public Optional<String> circuitoDelTransformador(String transformerId) {
        return transformador(transformerId).map(Transformador::circuitoId);
    }

    /** RF-01b: zona del transformador (la misma de su circuito, ver 03 §circuito/transformador). */
    public Optional<String> zonaDelTransformador(String transformerId) {
        return transformador(transformerId).map(Transformador::zona);
    }

    public int totalTransformadores() {
        return transformadoresPorId.size();
    }

    public int totalMedidores() {
        return medidoresPorId.size();
    }

    public int totalCircuitos() {
        return circuitosPorId.size();
    }
}
