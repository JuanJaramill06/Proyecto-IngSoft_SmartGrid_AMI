package com.icesi.smartgrid.monolito.alarmas;

/**
 * Observer (Sesion 26), participante {@code IObs}: quien recibe los avisos.
 * Docs/specs/13-patrones-implementacion.md §2.
 */
public interface IObs {

    /**
     * Recibe un aviso. Devuelve {@code false} si ya no puede recibir mas (conexion cerrada):
     * el sujeto lo quita para no dejar <i>lapsed listeners</i>.
     */
    boolean update(AvisoAlarma aviso);

    /** El observador solo quiere avisos de estos circuitos (zona del operador, RF-28b). */
    boolean interesadoEn(String circuitoId);

    /** Cierra la conexion (al apagar el servicio). Por defecto no hace nada. */
    default void cerrar() {
    }
}
