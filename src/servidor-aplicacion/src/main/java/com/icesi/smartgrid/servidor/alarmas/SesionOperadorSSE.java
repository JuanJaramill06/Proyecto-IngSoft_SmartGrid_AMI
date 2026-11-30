package com.icesi.smartgrid.servidor.alarmas;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;

public class SesionOperadorSSE implements IObs {

    private final SseEmitter emisor;
    private final Set<String> circuitos;

    public SesionOperadorSSE(SseEmitter emisor, Set<String> circuitos, ISub sujeto) {
        this.emisor = emisor;
        this.circuitos = Set.copyOf(circuitos);
        emisor.onCompletion(() -> sujeto.detach(this));
        emisor.onTimeout(() -> sujeto.detach(this));
        emisor.onError(error -> sujeto.detach(this));
    }

    @Override
    public boolean update(AvisoAlarma aviso) {
        try {
            emisor.send(SseEmitter.event().name("alarma").id(Long.toString(aviso.id())).data(aviso));
            return true;
        } catch (IOException | IllegalStateException conexionCerrada) {
            cerrarSinPropagar(conexionCerrada);
            return false;
        }
    }

    private void cerrarSinPropagar(Exception causa) {
        try {
            emisor.completeWithError(causa);
        } catch (RuntimeException yaCerrada) {
        }
    }

    @Override
    public boolean interesadoEn(String circuitoId) {
        return circuitos.isEmpty() || circuitos.contains(circuitoId);
    }

    @Override
    public void cerrar() {
        emisor.complete();
    }

    public SseEmitter emisor() {
        return emisor;
    }
}
