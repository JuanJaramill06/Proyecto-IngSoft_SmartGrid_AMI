package com.icesi.smartgrid.simulador;

import java.time.Instant;

public record ResultadoEnvio(
        Instant tEnvio,
        String meterId,
        int codigoRespuesta,
        long latenciaMs,
        int reintentos,
        boolean exito
) {
}
