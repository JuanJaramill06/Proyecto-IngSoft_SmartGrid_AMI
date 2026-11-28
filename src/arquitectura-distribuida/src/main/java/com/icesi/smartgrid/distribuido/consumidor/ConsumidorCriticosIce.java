package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorCriticos;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.Current;

/**
 * Servant de {@code enviarCritico} (13 §6): lo que el {@code emisor-confiable} del receptor
 * invoca TWOWAY, localizando la identidad {@value #IDENTIDAD} por IceGrid (replica-group de
 * consumidores). Vuelve normal solo despues de que {@link ControlIdempotencia} confirmo la
 * transaccion; si algo falla, la excepcion llega al emisor y el critico sigue PENDIENTE en su
 * outbox. No pasa por el bufer: un critico se confirma cuando ya esta en disco.
 */
public class ConsumidorCriticosIce implements ConsumidorCriticos {

    public static final String IDENTIDAD = "consumidor-criticos";

    private final ControlIdempotencia control;

    public ConsumidorCriticosIce(ControlIdempotencia control) {
        this.control = control;
    }

    @Override
    public void enviarCritico(LecturaValidada lectura, Current actual) {
        control.recibir(lectura);
    }
}
