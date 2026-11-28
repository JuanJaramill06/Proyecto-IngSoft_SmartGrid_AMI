package com.icesi.smartgrid.simulador;

import java.time.Instant;

/**
 * Lo que queda de un envio para el CSV de metricas (RF-18/AC-05-3): se registra tanto si el
 * servidor acepto (202) como si lo rechazo (400) o el envio nunca llego a confirmarse tras
 * agotar los reintentos (503/fallas de red). {@code codigoRespuesta} es 0 cuando no hubo
 * respuesta HTTP (conexion fallida en todos los intentos).
 */
public record ResultadoEnvio(
        Instant tEnvio,
        String meterId,
        int codigoRespuesta,
        long latenciaMs,
        int reintentos,
        boolean exito
) {
}
