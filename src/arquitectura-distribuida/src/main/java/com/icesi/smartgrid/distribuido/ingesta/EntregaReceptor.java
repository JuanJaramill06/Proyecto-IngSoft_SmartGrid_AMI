package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;

/**
 * La politica de entrega del receptor (D-18, 13 §6), en un solo lugar:
 * <ul>
 *   <li>NORMAL y eventos no criticos: <b>At-Most-Once</b>, publicados en IceStorm sin outbox
 *       (barato y rapido, {@link EntregaIceStorm});</li>
 *   <li>CRITICOS: <b>Exactly-Once en efecto</b>, outbox + {@code enviarCritico} twoway con
 *       reintento ({@link EmisorConfiable}).</li>
 * </ul>
 */
public class EntregaReceptor implements Entrega {

    private final EntregaIceStorm lecturas;
    private final EmisorConfiable criticos;

    public EntregaReceptor(EntregaIceStorm lecturas, EmisorConfiable criticos) {
        this.lecturas = lecturas;
        this.criticos = criticos;
    }

    @Override
    public void publicarLectura(LecturaValidada lectura) {
        lecturas.publicarLectura(lectura);
    }

    @Override
    public void entregarCritico(LecturaValidada lectura) {
        criticos.entregar(lectura);
    }
}
