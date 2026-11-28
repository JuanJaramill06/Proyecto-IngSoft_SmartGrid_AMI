package com.icesi.smartgrid.nucleo.analitica;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;

import java.util.Collection;
import java.util.List;

/**
 * Balance de energia mensual (docs/specs/06-analitica.md, D-07/D-08/D-13). Puro: sin I/O,
 * sin Spring (RNF-08); recibe las lecturas ya leidas por el llamador (monolito secuencial o
 * Master-Worker en el distribuido, ver 07 §9) y calcula sobre ellas.
 */
public final class CalculadorBalance {

    /** D-07: energia del mes = max - min de cumulative_kwh entre las lecturas dadas. */
    public double energiaMensual(Collection<Double> lecturasCumulativeKwh) {
        if (lecturasCumulativeKwh == null || lecturasCumulativeKwh.isEmpty()) {
            throw new IllegalArgumentException("se necesita al menos una lectura para calcular la energia del mes");
        }
        double max = Double.NEGATIVE_INFINITY;
        double min = Double.POSITIVE_INFINITY;
        for (double valor : lecturasCumulativeKwh) {
            max = Math.max(max, valor);
            min = Math.min(min, valor);
        }
        return max - min;
    }

    /** CUC "Obtener energia inyectada por mes": energia mensual del macromedidor del transformador. */
    public double energiaInyectada(Collection<Double> lecturasMacro) {
        return energiaMensual(lecturasMacro);
    }

    /** CUC "Sumar energia consumida por mes": suma de la energia mensual de cada medidor del transformador. */
    public double energiaConsumida(Collection<Collection<Double>> lecturasPorMedidor) {
        if (lecturasPorMedidor == null) {
            throw new IllegalArgumentException("lecturasPorMedidor es obligatorio");
        }
        double total = 0;
        for (Collection<Double> lecturasDeUnMedidor : lecturasPorMedidor) {
            total += energiaMensual(lecturasDeUnMedidor);
        }
        return total;
    }

    /**
     * CUC "Calcular balance de energia" + "Calcular porcentaje de perdidas no tecnicas":
     * perdida % = (macro - medidores) / macro * 100; clase segun D-08.
     * Si el macro no inyecto nada en el mes (energiaMacro == 0), la perdida % se reporta como 0
     * (NORMAL) para no dividir por cero; es un mes sin datos utiles, no un hallazgo de riesgo.
     */
    public ResultadoBalance balance(String transformerId, int mes,
                                     Collection<Double> lecturasMacro,
                                     Collection<Collection<Double>> lecturasPorMedidor) {
        double energiaMacro = energiaInyectada(lecturasMacro);
        double energiaMedidores = energiaConsumida(lecturasPorMedidor);
        double perdidaKwh = energiaMacro - energiaMedidores;
        double perdidaPct = energiaMacro == 0 ? 0 : (perdidaKwh / energiaMacro) * 100;
        ClaseRiesgo clase = ClaseRiesgo.clasificar(perdidaPct);

        return new ResultadoBalance(transformerId, mes, energiaMacro, energiaMedidores, perdidaKwh, perdidaPct, clase);
    }

    /**
     * CUC "Consolidar por circuito": suma los {@link ResultadoBalance} de los transformadores
     * del circuito en el mismo mes y reclasifica con el porcentaje de perdida consolidado.
     */
    public ResultadoBalanceCircuito consolidarCircuito(String circuitoId, int mes,
                                                        Collection<ResultadoBalance> resultadosTransformadores) {
        if (resultadosTransformadores == null || resultadosTransformadores.isEmpty()) {
            throw new IllegalArgumentException("se necesita al menos un resultado de transformador para consolidar");
        }
        double energiaMacro = 0;
        double energiaMedidores = 0;
        for (ResultadoBalance resultado : resultadosTransformadores) {
            if (resultado.mes() != mes) {
                throw new IllegalArgumentException(
                        "todos los resultados a consolidar deben ser del mismo mes (" + mes + "): " + resultado);
            }
            energiaMacro += resultado.energiaMacroKwh();
            energiaMedidores += resultado.energiaMedidoresKwh();
        }
        double perdidaKwh = energiaMacro - energiaMedidores;
        double perdidaPct = energiaMacro == 0 ? 0 : (perdidaKwh / energiaMacro) * 100;
        ClaseRiesgo clase = ClaseRiesgo.clasificar(perdidaPct);

        return new ResultadoBalanceCircuito(circuitoId, mes, energiaMacro, energiaMedidores, perdidaKwh, perdidaPct, clase);
    }

    /**
     * D-13: critico continuo si hay una racha de 3 o mas meses consecutivos en ALTO_RIESGO
     * dentro de la lista ordenada (una clase por mes, en orden).
     */
    public boolean esCriticoContinuo(List<ClaseRiesgo> clasesPorMesEnOrden) {
        if (clasesPorMesEnOrden == null) {
            throw new IllegalArgumentException("clasesPorMesEnOrden es obligatorio");
        }
        int racha = 0;
        for (ClaseRiesgo clase : clasesPorMesEnOrden) {
            racha = clase == ClaseRiesgo.ALTO_RIESGO ? racha + 1 : 0;
            if (racha >= 3) {
                return true;
            }
        }
        return false;
    }
}
