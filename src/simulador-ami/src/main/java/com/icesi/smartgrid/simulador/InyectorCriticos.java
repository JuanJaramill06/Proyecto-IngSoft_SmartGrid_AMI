package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;

import java.util.List;
import java.util.Random;

public class InyectorCriticos {

    private static final List<String> CRITICOS_GENERALES = List.of(
            CatalogoEventos.LAST_GASP, CatalogoEventos.TAMPER_ALARM);
    private static final List<String> CRITICOS_MACRO = List.of(
            CatalogoEventos.LAST_GASP, CatalogoEventos.TAMPER_ALARM, CatalogoEventos.OVERLOAD);

    private final double pctCriticos;
    private final Random aleatorio;

    public InyectorCriticos(double pctCriticos, long semilla) {
        if (pctCriticos < 0 || pctCriticos > 1) {
            throw new IllegalArgumentException("pctCriticos debe estar en [0,1]");
        }
        this.pctCriticos = pctCriticos;
        this.aleatorio = new Random(mezclar(semilla));
    }

    static long mezclar(long semilla) {
        long z = semilla + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public Datagrama aplicar(Datagrama datagrama) {
        if (aleatorio.nextDouble() >= pctCriticos) {
            return datagrama;
        }
        List<String> candidatos = datagrama.tipoDispositivo() == TipoDispositivo.MACROMEDIDOR
                ? CRITICOS_MACRO
                : CRITICOS_GENERALES;
        String elegido = candidatos.get(aleatorio.nextInt(candidatos.size()));
        return new Datagrama(datagrama.meterId(), datagrama.transformerId(), datagrama.timestamp(),
                datagrama.voltageRms(), datagrama.activePower(), datagrama.cumulativeKwh(), elegido,
                datagrama.circuitoId(), datagrama.zona());
    }
}
