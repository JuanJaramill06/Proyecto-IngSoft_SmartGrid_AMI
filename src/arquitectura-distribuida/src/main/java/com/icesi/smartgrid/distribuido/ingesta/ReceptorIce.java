package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngesta;
import com.zeroc.Ice.Current;

import java.util.concurrent.CompletionStage;

/**
 * Servant ICE del receptor-datagramas: lo que se registra en el {@code ReceptorAdapter} con la
 * identidad {@value #IDENTIDAD}. En el patron Broker (13 §4) es el {@code Server}; el esqueleto
 * generado del Slice es el {@code Server-Side Proxy}.
 *
 * <p>Despacho asincrono (AMD): entrega la peticion al {@link PoolValidacion} y devuelve el
 * {@link CompletionStage}; ICE envia la respuesta cuando el pool termina, sin bloquear sus hilos.</p>
 */
public class ReceptorIce implements ServicioIngesta {

    /** Identidad bien conocida: IceGrid la resuelve al replica-group de receptores (D-26). */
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
