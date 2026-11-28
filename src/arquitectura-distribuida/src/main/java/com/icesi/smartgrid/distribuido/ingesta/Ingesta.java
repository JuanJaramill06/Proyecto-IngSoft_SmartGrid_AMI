package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;

/**
 * Proxy (Sesion 26), participante {@code AbstractOriginal} (13 §1): lo que ofrece el servicio de
 * ingesta, sin nada de ICE. Lo implementan el {@code Original} ({@link ServicioIngestaReal}) y el
 * {@code Proxy} ({@link ProxyProteccionIngesta}); el cliente no sabe cual de los dos tiene.
 * {@link ReceptorIce} lo expone por ICE con despacho asincrono.
 */
public interface Ingesta {

    /** CUC "Transmitir telemetria" y "Registrar evento" (medidores, macros, terminales). */
    Respuesta enviarDatagrama(String claveDispositivo, Datagrama datagrama);

    /** CUC "Registrar evento" desde una terminal de campo o una cuadrilla. */
    Respuesta enviarEvento(String claveDispositivo, Datagrama evento, String origen, String descripcion);
}
