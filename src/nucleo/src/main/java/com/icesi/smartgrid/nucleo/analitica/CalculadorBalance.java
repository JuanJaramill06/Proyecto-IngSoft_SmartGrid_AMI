package com.icesi.smartgrid.nucleo.analitica;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;

import java.util.Collection;
import java.util.List;

public final class CalculadorBalance {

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

    public double energiaInyectada(Collection<Double> lecturasMacro) {
        return energiaMensual(lecturasMacro);
    }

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
