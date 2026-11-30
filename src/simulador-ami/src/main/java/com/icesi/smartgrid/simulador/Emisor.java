package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

public interface Emisor {

    ResultadoEnvio enviarDatagrama(Datagrama datagrama);

    ResultadoEnvio enviarEventoCampo(Datagrama datagrama, String origen, String descripcion);
}
