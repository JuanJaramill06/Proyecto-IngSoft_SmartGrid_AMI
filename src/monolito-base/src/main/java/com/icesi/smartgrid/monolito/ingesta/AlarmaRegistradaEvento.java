package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;

/**
 * Aviso interno de que se guardo una alarma nueva. Se publica DESPUES de confirmar la
 * transaccion, asi nadie notifica una alarma que no quedo guardada. Lo escucha la
 * notificacion por SSE dentro del mismo proceso (RF-11).
 */
public record AlarmaRegistradaEvento(AlarmaRegistrada alarma) {
}
