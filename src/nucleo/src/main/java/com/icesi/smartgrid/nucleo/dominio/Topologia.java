package com.icesi.smartgrid.nucleo.dominio;

/**
 * Topologia de la red cargada en memoria (docs/specs/01-contrato-datagrama.md, flujo
 * "Combinar datos de red"). El Validador solo necesita saber si un transformador existe;
 * la topologia completa (circuitos, medidores, zonas) es responsabilidad de 02-nucleo-dominio.
 */
public interface Topologia {

    boolean existeTransformador(String transformerId);
}
