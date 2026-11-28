package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturasPrx;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.LocalException;
import com.zeroc.IceStorm.NoSuchTopic;
import com.zeroc.IceStorm.TopicExists;
import com.zeroc.IceStorm.TopicManagerPrx;
import com.zeroc.IceStorm.TopicPrx;

/**
 * Asynchronous Queuing (Sesion 27, Erl; 13 §5) sobre IceStorm. Participantes:
 * <ul>
 *   <li>{@code IMessageProducer} / {@code ServiceConsumer} = esta clase ({@code publicador-confiable}
 *       del receptor-datagramas): encola y no espera;</li>
 *   <li>{@code MessageQueue} = los topicos IceStorm {@value #TOPICO_LECTURAS} y
 *       {@value #TOPICO_CRITICOS} (cola interna por suscriptor);</li>
 *   <li>{@code IMessageConsumer} / {@code ServiceProvider} = cada consumidor-datagramas suscrito.</li>
 * </ul>
 * Las lecturas se publican <b>oneway</b>: el receptor no espera al consumidor y libera su hilo
 * enseguida (RF-25); At-Most-Once para NORMAL (D-18). Si IceStorm no esta disponible, la
 * publicacion falla con {@link Entrega.Saturado} y el receptor responde 503.
 *
 * <p>Los criticos van, por ahora, al topico {@value #TOPICO_CRITICOS} en modo <b>twoway</b> (el
 * receptor sabe al menos que IceStorm los acepto). El commit siguiente los pasa a
 * Reliable Messaging (outbox + {@code enviarCritico}).</p>
 */
public class EntregaIceStorm implements Entrega {

    public static final String TOPICO_LECTURAS = "topic.lecturas";
    public static final String TOPICO_CRITICOS = "topic.criticos";
    public static final String TOPICO_DLQ = "topic.lecturas.dlq";

    private final ConsumidorLecturasPrx publicadorLecturas;
    private final ConsumidorLecturasPrx publicadorCriticos;

    public EntregaIceStorm(TopicManagerPrx topicos) {
        this.publicadorLecturas = ConsumidorLecturasPrx.uncheckedCast(
                topico(topicos, TOPICO_LECTURAS).getPublisher().ice_oneway());
        this.publicadorCriticos = ConsumidorLecturasPrx.uncheckedCast(
                topico(topicos, TOPICO_CRITICOS).getPublisher().ice_twoway());
    }

    /** El topico existe o se crea (varias replicas del receptor pueden arrancar a la vez). */
    public static TopicPrx topico(TopicManagerPrx topicos, String nombre) {
        try {
            return topicos.retrieve(nombre);
        } catch (NoSuchTopic noExiste) {
            try {
                return topicos.create(nombre);
            } catch (TopicExists otraReplicaLoCreo) {
                try {
                    return topicos.retrieve(nombre);
                } catch (NoSuchTopic imposible) {
                    throw new IllegalStateException("el topico " + nombre + " desaparecio", imposible);
                }
            }
        }
    }

    @Override
    public void publicarLectura(LecturaValidada lectura) {
        try {
            publicadorLecturas.lectura(lectura);
        } catch (LocalException e) {
            throw new Saturado("IceStorm no disponible (" + e.ice_id() + ")");
        }
    }

    @Override
    public void entregarCritico(LecturaValidada lectura) {
        try {
            publicadorCriticos.lectura(lectura);
        } catch (LocalException e) {
            throw new Saturado("IceStorm no disponible (" + e.ice_id() + ")");
        }
    }
}
