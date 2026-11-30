package com.icesi.smartgrid.servidor.alarmas;

import com.icesi.smartgrid.nucleo.dominio.EstadoAlarma;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class AlarmaSujeto implements ISub, SmartLifecycle {

    private static final int LOTE = 200;

    private final List<IObs> observadores = new CopyOnWriteArrayList<>();
    private final RepositorioAlarmas alarmas;
    private final AtomicLong marca = new AtomicLong(-1);
    private volatile boolean activo;

    public AlarmaSujeto(RepositorioAlarmas alarmas) {
        this.alarmas = alarmas;
    }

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

    @Scheduled(fixedDelay = 2000)
    public void revisarNuevas() {
        if (observadores.isEmpty()) {
            return;
        }
        List<AlarmaRegistrada> recientes = alarmas.porEstado(EstadoAlarma.NUEVA, LOTE);
        long tope = marca.get();
        List<AlarmaRegistrada> nuevas = new ArrayList<>();
        for (AlarmaRegistrada a : recientes) {
            if (a.id() > tope) {
                nuevas.add(a);
            }
        }
        if (nuevas.isEmpty()) {
            return;
        }
        nuevas.sort(Comparator.comparingLong(AlarmaRegistrada::id));
        long nuevoTope = tope;
        for (AlarmaRegistrada a : nuevas) {
            notifyObservers(AvisoAlarma.de(a));
            nuevoTope = Math.max(nuevoTope, a.id());
        }
        marca.compareAndSet(tope, nuevoTope);
    }

    public int cantidadObservadores() {
        return observadores.size();
    }

    @Override
    public void start() {
        alarmas.porEstado(EstadoAlarma.NUEVA, 1).stream().findFirst().ifPresent(a -> marca.set(a.id()));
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
