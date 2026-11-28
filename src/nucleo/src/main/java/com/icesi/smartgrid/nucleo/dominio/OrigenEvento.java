package com.icesi.smartgrid.nucleo.dominio;

/**
 * Origen de un evento (docs/specs/03-base-de-datos.md, tabla {@code evento}).
 */
public enum OrigenEvento {
    /** Viene de la telemetria normal de un medidor o macromedidor. */
    TELEMETRIA,
    /** Lo reporta una terminal portatil de campo. */
    TERMINAL,
    /** Lo reporta un tecnico de cuadrilla (CUC: Registrar evento de cuadrilla). */
    CUADRILLA
}
