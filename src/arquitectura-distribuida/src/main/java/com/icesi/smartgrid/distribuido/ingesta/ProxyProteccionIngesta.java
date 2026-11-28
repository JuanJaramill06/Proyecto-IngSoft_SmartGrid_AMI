package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngesta;
import com.zeroc.Ice.Current;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Proxy (Sesion 26), variante <b>Protection Proxy</b> (13 §1): es lo que IceGrid publica como
 * "receptor-datagramas". Participantes:
 * <ul>
 *   <li>{@code AbstractOriginal} = {@link ServicioIngesta} (interfaz generada del Slice);</li>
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
public class ProxyProteccionIngesta implements ServicioIngesta {

    private static final System.Logger LOG = System.getLogger(ProxyProteccionIngesta.class.getName());

    private final ServicioIngesta original;
    private final ClavesDispositivo claves;
    private final AtomicLong rechazadosSinCredencial = new AtomicLong();
    private final AtomicLong delegados = new AtomicLong();

    public ProxyProteccionIngesta(ServicioIngesta original, ClavesDispositivo claves) {
        this.original = original;
        this.claves = claves;
    }

    @Override
    public Respuesta enviarDatagrama(String claveDispositivo, Datagrama datagrama, Current actual) {
        if (datagrama == null || !claves.validaParaDispositivo(datagrama.meterId, claveDispositivo)) {
            return rechazar(datagrama == null ? null : datagrama.meterId);
        }
        delegados.incrementAndGet();
        return original.enviarDatagrama(claveDispositivo, datagrama, actual);
    }

    @Override
    public Respuesta enviarEvento(String claveDispositivo, Datagrama evento, String origen, String descripcion,
                                  Current actual) {
        // Una cuadrilla usa su propia clave; una terminal, la de su tipo de dispositivo.
        boolean autorizado = evento != null && ("CUADRILLA".equals(origen)
                ? claves.validaParaCuadrilla(claveDispositivo)
                : claves.validaParaDispositivo(evento.meterId, claveDispositivo));
        if (!autorizado) {
            return rechazar(evento == null ? null : evento.meterId);
        }
        delegados.incrementAndGet();
        return original.enviarEvento(claveDispositivo, evento, origen, descripcion, actual);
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
