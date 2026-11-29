package com.icesi.smartgrid.nucleo.dominio;

/**
 * Topologia de la red cargada en memoria (docs/specs/01-contrato-datagrama.md, flujo
 * "Combinar datos de red"). El Validador solo necesita saber si un transformador existe;
 * la topologia completa (circuitos, medidores, zonas) es responsabilidad de 02-nucleo-dominio.
 */
public interface Topologia {

    boolean existeTransformador(String transformerId);

    /**
     * @return si {@code meterId} es un medidor o macromedidor fijo registrado bajo ESE
     * transformador. Metodo {@code default} (permisivo) para que {@link Topologia} siga siendo
     * una interfaz funcional de un solo metodo donde ya se usa como lambda en pruebas que no
     * necesitan esta regla.
     */
    default boolean medidorPerteneceATransformador(String meterId, String transformerId) {
        return true;
    }
}
