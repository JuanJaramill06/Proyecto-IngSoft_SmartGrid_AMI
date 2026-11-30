package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturaDescartada;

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
