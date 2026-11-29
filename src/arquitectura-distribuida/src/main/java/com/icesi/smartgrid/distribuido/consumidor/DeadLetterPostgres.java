package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturaDescartada;

/**
 * Dead-letter real de 13 §5 / RF-30b: antes se publicaba en el topico IceStorm
 * {@code topic.lecturas.dlq}, pero IceStorm descarta lo publicado en un topico sin
 * suscriptor, asi que ese "dead-letter" no guardaba nada si nadie estaba escuchando en ese
 * instante. Ahora el consumidor inserta directamente en {@code lectura_descartada}
 * (PostgreSQL), que no depende de que haya alguien suscrito.
 */
public class DeadLetterPostgres implements BuferLecturas.DeadLetter {

    private static final System.Logger LOG = System.getLogger(DeadLetterPostgres.class.getName());

    private final RepositorioLecturaDescartada repositorio;

    public DeadLetterPostgres(RepositorioLecturaDescartada repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    public void enviar(LecturaValidada lectura, String motivo) {
        Datagrama d = lectura.datagrama;
        LOG.log(System.Logger.Level.WARNING, "lectura_descartada: {0} {1}: {2}", d.meterId, d.timestamp, motivo);
        repositorio.guardar(d.meterId, d.transformerId, d.timestamp, d.voltageRms, d.activePower, d.cumulativeKwh,
                d.eventCode, motivo, lectura.circuitoId, lectura.zona, lectura.origen, lectura.descripcion);
    }
}
