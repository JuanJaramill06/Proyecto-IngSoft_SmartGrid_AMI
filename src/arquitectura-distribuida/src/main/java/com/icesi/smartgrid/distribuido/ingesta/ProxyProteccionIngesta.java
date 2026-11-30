package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;

import java.util.concurrent.atomic.AtomicLong;

public class ProxyProteccionIngesta implements Ingesta {

    private static final System.Logger LOG = System.getLogger(ProxyProteccionIngesta.class.getName());

    private final Ingesta original;
    private final ClavesDispositivo claves;
    private final AtomicLong rechazadosSinCredencial = new AtomicLong();
    private final AtomicLong delegados = new AtomicLong();

    public ProxyProteccionIngesta(Ingesta original, ClavesDispositivo claves) {
        this.original = original;
        this.claves = claves;
    }

    @Override
    public Respuesta enviarDatagrama(String claveDispositivo, Datagrama datagrama) {
        if (datagrama == null) {
            return rechazar(null);
        }
        if (tieneMeterId(datagrama.meterId) && !claves.validaParaDispositivo(datagrama.meterId, claveDispositivo)) {
            return rechazar(datagrama.meterId);
        }
        delegados.incrementAndGet();
        return original.enviarDatagrama(claveDispositivo, datagrama);
    }

    @Override
    public Respuesta enviarEvento(String claveDispositivo, Datagrama evento, String origen, String descripcion) {
        if (evento == null) {
            return rechazar(null);
        }
        if ("CUADRILLA".equals(origen)) {
            if (!claves.validaParaCuadrilla(claveDispositivo)) {
                return rechazar(evento.meterId);
            }
        } else if (tieneMeterId(evento.meterId) && !claves.validaParaDispositivo(evento.meterId, claveDispositivo)) {
            return rechazar(evento.meterId);
        }
        delegados.incrementAndGet();
        return original.enviarEvento(claveDispositivo, evento, origen, descripcion);
    }

    private static boolean tieneMeterId(String meterId) {
        return meterId != null && !meterId.isBlank();
    }

    private Respuesta rechazar(String meterId) {
        long n = rechazadosSinCredencial.incrementAndGet();
        if (n == 1 || n % 1000 == 0) {
            LOG.log(System.Logger.Level.WARNING, "receptor: {0} intentos sin credencial valida (ultimo meter_id={1})", n, meterId);
        }
        return new Respuesta(401, false, false, new String[]{"clave de dispositivo invalida para " + meterId});
    }

    public long rechazadosSinCredencial() {
        return rechazadosSinCredencial.get();
    }

    public long delegados() {
        return delegados.get();
    }
}
