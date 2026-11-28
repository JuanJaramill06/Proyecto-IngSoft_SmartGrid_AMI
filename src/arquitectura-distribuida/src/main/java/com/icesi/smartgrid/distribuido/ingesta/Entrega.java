package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;

/**
 * Hacia donde va lo que el receptor acepto. Separa el servicio de la mensajeria:
 * <ul>
 *   <li>{@link #publicarLectura}: Asynchronous Queuing (13 §5), topico IceStorm
 *       {@code topic.lecturas}, oneway, At-Most-Once (D-18). Commit 3.</li>
 *   <li>{@link #entregarCritico}: Reliable Messaging (13 §6), outbox + {@code enviarCritico}
 *       twoway, Exactly-Once en efecto. Commit 4.</li>
 * </ul>
 * Si la entrega no se puede aceptar ahora (cola llena, outbox inaccesible) lanza
 * {@link Saturado}: el receptor responde 503 y el dispositivo reintenta.
 */
public interface Entrega {

    void publicarLectura(LecturaValidada lectura);

    void entregarCritico(LecturaValidada lectura);

    /** No se puede aceptar ahora; el dispositivo debe reintentar (RF-04, 503). */
    class Saturado extends RuntimeException {
        public Saturado(String motivo) {
            super(motivo);
        }
    }
}
