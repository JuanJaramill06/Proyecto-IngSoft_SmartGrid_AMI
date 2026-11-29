package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Proxy (Sesion 26), variante <b>Protection Proxy</b> (13 §1): es lo que IceGrid publica como
 * "receptor-datagramas". Participantes:
 * <ul>
 *   <li>{@code AbstractOriginal} = {@link Ingesta};</li>
 *   <li>{@code Original} = {@link ServicioIngestaReal};</li>
 *   <li>{@code Proxy} = esta clase;</li>
 *   <li>{@code Client} = el dispositivo (o el simulador) que invoca por ICE.</li>
 * </ul>
 * Secuencia: {@code service()} -> pre-procesamiento (la clave corresponde al TIPO de dispositivo
 * que dice ser el meter_id) -> delega en el Original -> post-procesamiento (auditoria por
 * contadores) -> respuesta. Sin credencial valida responde 401 y el Original no se ejecuta
 * (AC-13-1).
 *
 * <p>Trade-off (13 §1): una indireccion y una comparacion de clave por llamada; se mide en E1.</p>
 */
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
        // Sin meter_id no hay nada que autenticar: se deja pasar para que el Original lo
        // rechace con el motivo real ("meter_id es obligatorio", RF-01), no con un 401 que lo
        // esconde y nunca persiste nada de todos modos.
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
        // Una cuadrilla usa su propia clave (no depende de meter_id); una terminal, la de su tipo.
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
        // Auditoria sin inundar el log bajo ataque: el primero y luego uno de cada mil.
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
