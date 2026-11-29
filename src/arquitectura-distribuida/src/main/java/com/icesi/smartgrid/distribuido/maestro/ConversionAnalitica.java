package com.icesi.smartgrid.distribuido.maestro;

import com.icesi.smartgrid.distribuido.contrato.ExtremoMedidor;
import com.icesi.smartgrid.distribuido.contrato.ResultadoParcialBalance;
import com.icesi.smartgrid.distribuido.contrato.TareaBalance;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;

import java.util.List;

/**
 * Convierte entre los tipos de dominio de {@code maestro-analitica} y los structs del contrato
 * Slice {@code ServicioAnalitica} (13 §4/§9): lo que cruza la invocacion ICE entre el maestro y
 * un worker-balance externo.
 */
final class ConversionAnalitica {

    private ConversionAnalitica() {
    }

    static ExtremoMedidor aIce(RepositorioLecturas.ExtremosMedidor extremo) {
        return new ExtremoMedidor(extremo.transformerId(), extremo.meterId(), extremo.esMacro(),
                extremo.minimoKwh(), extremo.maximoKwh(), extremo.lecturas());
    }

    static RepositorioLecturas.ExtremosMedidor deIce(ExtremoMedidor extremo) {
        return new RepositorioLecturas.ExtremosMedidor(extremo.transformerId, extremo.meterId, extremo.esMacro,
                extremo.minimoKwh, extremo.maximoKwh, extremo.lecturas);
    }

    static TareaBalance aIce(ColaTrabajos.Entrega entrega) {
        Tarea tarea = entrega.tarea();
        ExtremoMedidor macro = aIce(tarea.macro());
        List<ExtremoMedidor> medidores = tarea.medidores().stream().map(ConversionAnalitica::aIce).toList();
        return new TareaBalance(entrega.id(), tarea.transformerId(), tarea.mes(), macro,
                medidores.toArray(new ExtremoMedidor[0]));
    }

    static Tarea deIce(TareaBalance tarea) {
        List<RepositorioLecturas.ExtremosMedidor> medidores = List.of(tarea.medidores).stream()
                .map(ConversionAnalitica::deIce).toList();
        return new Tarea(tarea.transformerId, tarea.mes, deIce(tarea.macro), medidores);
    }

    static ResultadoParcialBalance aIce(long entregaId, ResultadoBalance resultado) {
        return new ResultadoParcialBalance(entregaId, resultado.transformerId(), resultado.mes(),
                resultado.energiaMacroKwh(), resultado.energiaMedidoresKwh(), resultado.perdidaKwh(),
                resultado.perdidaPct(), resultado.clase().name());
    }

    static ResultadoBalance deIce(ResultadoParcialBalance resultado) {
        return new ResultadoBalance(resultado.transformerId, resultado.mes, resultado.energiaMacroKwh,
                resultado.energiaMedidoresKwh, resultado.perdidaKwh, resultado.perdidaPct,
                ClaseRiesgo.valueOf(resultado.clase));
    }
}
