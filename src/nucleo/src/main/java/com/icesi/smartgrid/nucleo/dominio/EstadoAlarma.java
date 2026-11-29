package com.icesi.smartgrid.nucleo.dominio;

/**
 * Estado de una alarma (docs/specs/03-base-de-datos.md, tabla {@code alarma}).
 */
public enum EstadoAlarma {
    /** Registrada y notificada a los operadores de la zona (R15: "registrado" y "notificado"). */
    NUEVA,
    /** Un operador la tomo (R15 "en atencion"); queda quien y cuando. */
    ATENDIDA,
    /** La causa se resolvio (R15 "normalizado", CUC S-05 paso 6); queda cuando. */
    NORMALIZADA
}
