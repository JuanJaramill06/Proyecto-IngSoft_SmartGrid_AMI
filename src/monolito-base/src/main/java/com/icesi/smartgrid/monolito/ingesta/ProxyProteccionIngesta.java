package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;
import org.springframework.stereotype.Component;

@Component
public class ProxyProteccionIngesta {

    public static final String ENCABEZADO_CLAVE = "X-Device-Key";

    private final ClavesDispositivo claves;

    public ProxyProteccionIngesta(ClavesDispositivo claves) {
        this.claves = claves;
    }

    public void verificarDispositivo(String meterId, String clave) {
        if (meterId == null || meterId.isBlank()) {
            return;
        }
        if (!claves.validaParaDispositivo(meterId, clave)) {
            throw new CredencialInvalidaException("clave de dispositivo invalida para " + meterId);
        }
    }

    public void verificarEvento(String meterId, String origen, String clave) {
        if ("CUADRILLA".equals(origen)) {
            if (!claves.validaParaCuadrilla(clave)) {
                throw new CredencialInvalidaException("clave de cuadrilla invalida");
            }
            return;
        }
        verificarDispositivo(meterId, clave);
    }
}
