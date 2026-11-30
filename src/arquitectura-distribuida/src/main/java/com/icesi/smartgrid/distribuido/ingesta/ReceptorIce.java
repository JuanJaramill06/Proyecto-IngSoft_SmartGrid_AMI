package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngesta;
import com.zeroc.Ice.Current;

import java.util.concurrent.CompletionStage;

public class ReceptorIce implements ServicioIngesta {

    public static final String IDENTIDAD = "receptor-datagramas";

    private final PoolValidacion pool;

    public ReceptorIce(PoolValidacion pool) {
        this.pool = pool;
    }

    @Override
    public CompletionStage<Respuesta> enviarDatagramaAsync(String claveDispositivo, Datagrama datagrama,
                                                           Current actual) {
        return pool.enviarDatagrama(claveDispositivo, datagrama);
    }

    @Override
    public CompletionStage<Respuesta> enviarEventoAsync(String claveDispositivo, Datagrama evento, String origen,
                                                        String descripcion, Current actual) {
        return pool.enviarEvento(claveDispositivo, evento, origen, descripcion);
    }
}
