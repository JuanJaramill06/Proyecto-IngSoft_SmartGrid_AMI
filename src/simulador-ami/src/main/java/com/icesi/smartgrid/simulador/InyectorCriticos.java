package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;

import java.util.List;
import java.util.Random;

/**
 * Modo critico (RF-16): con probabilidad {@code pctCriticos}, reemplaza el {@code event_code}
 * NORMAL de un datagrama por uno critico. Para medidores y terminales eso es LAST_GASP o
 * TAMPER_ALARM (los dos que pide RF-16 literalmente); para macromedidores se agrega OVERLOAD,
 * que el contrato R12 solo permite en ese tipo de dispositivo (RF-19b).
 */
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
        // Semilla mezclada (SplitMix64): cada dispositivo usa semilla+indice, y con semillas
        // consecutivas el PRIMER nextDouble() de java.util.Random sale casi igual para todos;
        // en corridas cortas (1-2 mensajes por dispositivo) nunca se inyectaba un critico.
        this.aleatorio = new Random(mezclar(semilla));
    }

    /** SplitMix64: semillas vecinas dan estados sin correlacion; sigue siendo determinista (RF-19). */
    static long mezclar(long semilla) {
        long z = semilla + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Devuelve el mismo datagrama, o uno igual con un event_code critico inyectado. */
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
