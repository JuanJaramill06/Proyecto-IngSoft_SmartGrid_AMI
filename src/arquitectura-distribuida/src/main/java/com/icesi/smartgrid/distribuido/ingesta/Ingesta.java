package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;

public interface Ingesta {

    Respuesta enviarDatagrama(String claveDispositivo, Datagrama datagrama);

    Respuesta enviarEvento(String claveDispositivo, Datagrama evento, String origen, String descripcion);
}
