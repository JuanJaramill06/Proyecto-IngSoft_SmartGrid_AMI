package com.icesi.smartgrid.nucleo.dominio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

public final class ClavesDispositivo {

    private final Map<TipoDispositivo, byte[]> porTipo;
    private final byte[] cuadrillas;

    public ClavesDispositivo(Map<TipoDispositivo, String> porTipo, String cuadrillas) {
        this.porTipo = new EnumMap<>(TipoDispositivo.class);
        porTipo.forEach((tipo, clave) -> {
            if (clave != null && !clave.isBlank()) {
                this.porTipo.put(tipo, clave.getBytes(StandardCharsets.UTF_8));
            }
        });
        this.cuadrillas = cuadrillas == null || cuadrillas.isBlank() ? null : cuadrillas.getBytes(StandardCharsets.UTF_8);
    }

    public static ClavesDispositivo delEntorno(Map<String, String> entorno) {
        Map<TipoDispositivo, String> claves = new EnumMap<>(TipoDispositivo.class);
        claves.put(TipoDispositivo.SMART_METER, entorno.get("SMARTGRID_CLAVE_MEDIDORES"));
        claves.put(TipoDispositivo.MACROMEDIDOR, entorno.get("SMARTGRID_CLAVE_MACROS"));
        claves.put(TipoDispositivo.TERMINAL_CAMPO, entorno.get("SMARTGRID_CLAVE_TERMINALES"));
        return new ClavesDispositivo(claves, entorno.get("SMARTGRID_CLAVE_CUADRILLAS"));
    }

    public boolean validaParaDispositivo(String meterId, String clave) {
        return Optional.ofNullable(TipoDispositivo.deducir(meterId))
                .map(porTipo::get)
                .map(esperada -> iguales(esperada, clave))
                .orElse(false);
    }

    public boolean validaParaCuadrilla(String clave) {
        return cuadrillas != null && iguales(cuadrillas, clave);
    }

    private static boolean iguales(byte[] esperada, String recibida) {
        return recibida != null && MessageDigest.isEqual(esperada, recibida.getBytes(StandardCharsets.UTF_8));
    }
}
