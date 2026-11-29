package com.icesi.smartgrid.nucleo.dominio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * Credenciales de dispositivo por tipo (spec 08: "los dispositivos se autentican con una clave
 * de dispositivo por tipo, configurada por variable de entorno"). Sin valores por defecto: si
 * falta una clave, ese tipo de dispositivo no puede enviar (RNF-02). Sin dependencias de Spring
 * ni de ICE: la usan por igual {@code monolito-base} (HTTP, {@code ProxyProteccionIngesta}
 * propio) y {@code arquitectura-distribuida} (ICE, su {@code ProxyProteccionIngesta}), RF-13.
 *
 * <ul>
 *   <li>{@code SMARTGRID_CLAVE_MEDIDORES}: Smart Meters ({@code SM-})</li>
 *   <li>{@code SMARTGRID_CLAVE_MACROS}: macromedidores ({@code MACRO-T-})</li>
 *   <li>{@code SMARTGRID_CLAVE_TERMINALES}: terminales de campo ({@code TERM-})</li>
 *   <li>{@code SMARTGRID_CLAVE_CUADRILLAS}: reportes de cuadrilla ({@code POST /api/eventos} con origen CUADRILLA)</li>
 * </ul>
 */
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

    /** Lee las claves de las variables de entorno. */
    public static ClavesDispositivo delEntorno(Map<String, String> entorno) {
        Map<TipoDispositivo, String> claves = new EnumMap<>(TipoDispositivo.class);
        claves.put(TipoDispositivo.SMART_METER, entorno.get("SMARTGRID_CLAVE_MEDIDORES"));
        claves.put(TipoDispositivo.MACROMEDIDOR, entorno.get("SMARTGRID_CLAVE_MACROS"));
        claves.put(TipoDispositivo.TERMINAL_CAMPO, entorno.get("SMARTGRID_CLAVE_TERMINALES"));
        return new ClavesDispositivo(claves, entorno.get("SMARTGRID_CLAVE_CUADRILLAS"));
    }

    /** La clave corresponde al tipo de dispositivo que dice ser el {@code meterId}. */
    public boolean validaParaDispositivo(String meterId, String clave) {
        return Optional.ofNullable(TipoDispositivo.deducir(meterId))
                .map(porTipo::get)
                .map(esperada -> iguales(esperada, clave))
                .orElse(false);
    }

    public boolean validaParaCuadrilla(String clave) {
        return cuadrillas != null && iguales(cuadrillas, clave);
    }

    /** Comparacion en tiempo constante: no revela por cuanto se fallo. */
    private static boolean iguales(byte[] esperada, String recibida) {
        return recibida != null && MessageDigest.isEqual(esperada, recibida.getBytes(StandardCharsets.UTF_8));
    }
}
