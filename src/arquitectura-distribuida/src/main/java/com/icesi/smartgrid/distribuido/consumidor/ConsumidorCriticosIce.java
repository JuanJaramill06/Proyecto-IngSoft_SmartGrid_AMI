package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorCriticos;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.Current;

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
