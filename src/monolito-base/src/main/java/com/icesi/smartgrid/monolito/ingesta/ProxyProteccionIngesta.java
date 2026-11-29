package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;
import org.springframework.stereotype.Component;

/**
 * Proxy (Protection Proxy, 13 §1) del lado del monolito para la ingesta HTTP: equivalente a
 * {@code ProxyProteccionIngesta} de {@code arquitectura-distribuida} (misma logica, RF-13),
 * pero aqui la credencial llega en un encabezado HTTP ({@value #ENCABEZADO_CLAVE}) en vez de
 * como parametro de la invocacion ICE, porque el monolito recibe por HTTP (ver
 * {@code ProxyProteccionApi}, que protege las rutas de sesion; esta es la de clave de
 * dispositivo, spec 08: "Dispositivos... se autentican con una clave de dispositivo por tipo").
 */
@Component
public class ProxyProteccionIngesta {

    public static final String ENCABEZADO_CLAVE = "X-Device-Key";

    private final ClavesDispositivo claves;

    public ProxyProteccionIngesta(ClavesDispositivo claves) {
        this.claves = claves;
    }

    /**
     * CUC "Transmitir telemetria": la clave corresponde al tipo de dispositivo del
     * {@code meterId}. Sin {@code meter_id} no hay nada que autenticar (ningun tipo de
     * dispositivo se deduce de un campo vacio): se deja pasar para que la validacion de campos
     * (RF-01) lo rechace con 400 "meter_id es obligatorio", no con un 401 que esconde el motivo
     * real y nunca persiste nada de todos modos.
     */
    public void verificarDispositivo(String meterId, String clave) {
        if (meterId == null || meterId.isBlank()) {
            return;
        }
        if (!claves.validaParaDispositivo(meterId, clave)) {
            throw new CredencialInvalidaException("clave de dispositivo invalida para " + meterId);
        }
    }

    /** CUC "Registrar evento": una cuadrilla usa su propia clave (no depende de {@code meterId}); una terminal, la de su tipo. */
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
