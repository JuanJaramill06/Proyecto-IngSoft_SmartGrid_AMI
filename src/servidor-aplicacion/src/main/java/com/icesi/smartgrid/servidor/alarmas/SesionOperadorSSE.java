package com.icesi.smartgrid.servidor.alarmas;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;

/**
 * Observer (Sesion 26), participante {@code Observer}: la conexion SSE de un operador.
 * Si se cierra, expira o falla al escribir, se quita del sujeto (evita <i>lapsed listeners</i>,
 * spec 13 §2).
 */
public class SesionOperadorSSE implements IObs {

    private final SseEmitter emisor;
    private final Set<String> circuitos;

    /** @param circuitos vacio = todos los circuitos */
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

    /**
     * Si el cliente ya se fue, el contenedor puede haber cerrado la conexion por su cuenta y
     * completeWithError tambien falla ("AsyncContext after an error had occurred"). Ese error
     * no le importa a nadie: la sesion se descarta igual.
     */
    private void cerrarSinPropagar(Exception causa) {
        try {
            emisor.completeWithError(causa);
        } catch (RuntimeException yaCerrada) {
            // la conexion ya estaba cerrada; nada mas que hacer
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
