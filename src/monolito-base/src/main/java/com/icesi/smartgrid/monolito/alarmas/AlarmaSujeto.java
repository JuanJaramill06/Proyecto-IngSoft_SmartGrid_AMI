package com.icesi.smartgrid.monolito.alarmas;

import com.icesi.smartgrid.monolito.ingesta.AlarmaRegistradaEvento;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Observer (Sesion 26), participante {@code Subject}: las sesiones de los operadores se
 * suscriben ({@code attach}) y cada alarma nueva se les avisa ({@code notifyObservers}).
 *
 * <p>En el monolito todo pasa en el mismo proceso (RF-11): el aviso sale en el mismo hilo
 * de la peticion de ingesta, despues de confirmar la transaccion. Es deliberadamente simple
 * (RNF-10): con muchos operadores lentos, la ingesta los espera; esa es la diferencia que
 * se mide contra el distribuido (E5).</p>
 */
@Component
public class AlarmaSujeto implements ISub, SmartLifecycle {

    // Copia al escribir: se recorre en cada aviso y casi nunca cambia (solo al conectar/desconectar).
    private final List<IObs> observadores = new CopyOnWriteArrayList<>();
    private volatile boolean activo;

    @Override
    public void attach(IObs observador) {
        observadores.add(observador);
    }

    @Override
    public void detach(IObs observador) {
        observadores.remove(observador);
    }

    /**
     * Avisa solo a los interesados en el circuito y quita a los que ya no responden. Un
     * observador roto (que falla o lanza una excepcion) se descarta sin afectar a los demas
     * ni a quien publico la alarma.
     */
    @Override
    public void notifyObservers(AvisoAlarma aviso) {
        for (IObs observador : observadores) {
            boolean sigueVivo;
            try {
                sigueVivo = !observador.interesadoEn(aviso.circuitoId()) || observador.update(aviso);
            } catch (RuntimeException roto) {
                sigueVivo = false;
            }
            if (!sigueVivo) {
                detach(observador);
            }
        }
    }

    /** Puente con la ingesta: cada alarma nueva confirmada se avisa. */
    @EventListener
    public void alRegistrarAlarma(AlarmaRegistradaEvento evento) {
        notifyObservers(AvisoAlarma.de(evento.alarma()));
    }

    public int cantidadObservadores() {
        return observadores.size();
    }

    // ------------------------------------------------------------------ ciclo de vida
    // Al apagar, las conexiones SSE se cierran ANTES del apagado "graceful" del servidor web
    // (fase mas alta = se detiene primero). Si no, el servidor esperaria hasta 30 s por cada
    // conexion abierta, que nunca termina sola, y `docker compose stop` se demoraria.

    @Override
    public void start() {
        activo = true;
    }

    @Override
    public void stop() {
        observadores.forEach(IObs::cerrar);
        observadores.clear();
        activo = false;
    }

    @Override
    public boolean isRunning() {
        return activo;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
