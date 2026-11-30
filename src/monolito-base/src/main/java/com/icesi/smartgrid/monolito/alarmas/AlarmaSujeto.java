package com.icesi.smartgrid.monolito.alarmas;

import com.icesi.smartgrid.monolito.ingesta.AlarmaRegistradaEvento;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class AlarmaSujeto implements ISub, SmartLifecycle {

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

    @EventListener
    public void alRegistrarAlarma(AlarmaRegistradaEvento evento) {
        notifyObservers(AvisoAlarma.de(evento.alarma()));
    }

    public int cantidadObservadores() {
        return observadores.size();
    }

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
