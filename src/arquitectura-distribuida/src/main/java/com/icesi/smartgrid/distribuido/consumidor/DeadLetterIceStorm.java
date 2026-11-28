package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturasPrx;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.distribuido.ingesta.EntregaIceStorm;
import com.zeroc.IceStorm.TopicManagerPrx;

/**
 * Dead-letter de 13 §5 / RF-30b: lo que el consumidor no pudo guardar ni reintentando de a una
 * se publica en el topico IceStorm {@code topic.lecturas.dlq}, para revisarlo aparte sin frenar
 * al resto. El motivo queda en el log del consumidor.
 */
public class DeadLetterIceStorm implements BuferLecturas.DeadLetter {

    private static final System.Logger LOG = System.getLogger(DeadLetterIceStorm.class.getName());

    private final ConsumidorLecturasPrx publicador;

    public DeadLetterIceStorm(TopicManagerPrx topicos) {
        this.publicador = ConsumidorLecturasPrx.uncheckedCast(
                EntregaIceStorm.topico(topicos, EntregaIceStorm.TOPICO_DLQ).getPublisher().ice_oneway());
    }

    @Override
    public void enviar(LecturaValidada lectura, String motivo) {
        LOG.log(System.Logger.Level.WARNING, "a {0}: {1} {2}: {3}", EntregaIceStorm.TOPICO_DLQ,
                lectura.datagrama.meterId, lectura.datagrama.timestamp, motivo);
        publicador.lectura(lectura);
    }
}
