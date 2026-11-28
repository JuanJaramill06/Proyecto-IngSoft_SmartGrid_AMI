package com.icesi.smartgrid.simulador;

/**
 * Lo que se reporta al terminar una corrida (AC-05-1): tasa pedida vs. real alcanzada y si
 * cae dentro del margen de +-5 %, mas el desglose de exitos/rechazos.
 */
public record ReporteCorrida(
        double tasaPedidaMsgPorSegundo,
        double tasaRealMsgPorSegundo,
        boolean dentroDeTolerancia,
        long totalEnviados,
        long totalExitosos,
        long totalRechazados
) {
}
