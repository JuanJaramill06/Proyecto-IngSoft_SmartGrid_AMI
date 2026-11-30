package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturasPrx;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.LocalException;
import com.zeroc.IceStorm.NoSuchTopic;
import com.zeroc.IceStorm.TopicExists;
import com.zeroc.IceStorm.TopicManagerPrx;
import com.zeroc.IceStorm.TopicPrx;

public class EntregaIceStorm {

    public static final String TOPICO_LECTURAS = "topic.lecturas";

    private final ConsumidorLecturasPrx publicadorLecturas;

    public EntregaIceStorm(TopicManagerPrx topicos) {
        this.publicadorLecturas = ConsumidorLecturasPrx.uncheckedCast(
                topico(topicos, TOPICO_LECTURAS).getPublisher().ice_oneway());
    }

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

    public void publicarLectura(LecturaValidada lectura) {
        try {
            publicadorLecturas.lectura(lectura);
        } catch (LocalException e) {
            throw new Entrega.Saturado("IceStorm no disponible (" + e.ice_id() + ")");
        }
    }
}
