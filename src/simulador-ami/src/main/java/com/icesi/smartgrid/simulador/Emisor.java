package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

/**
 * Lo que un dispositivo simulado necesita para enviar (RF-18/RF-19b). {@link ClienteEnvio} es
 * la implementacion real por HTTP; separarlo en interfaz deja probar la orquestacion de
 * concurrencia (commit 4) sin levantar un servidor de verdad.
 */
public interface Emisor {

    ResultadoEnvio enviarDatagrama(Datagrama datagrama);

    ResultadoEnvio enviarEventoCampo(Datagrama datagrama, String origen, String descripcion);
}
