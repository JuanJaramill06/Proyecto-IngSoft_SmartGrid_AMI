package com.icesi.smartgrid.simulador;

public record ReporteCorrida(
        double tasaPedidaMsgPorSegundo,
        double tasaRealMsgPorSegundo,
        boolean dentroDeTolerancia,
        long totalEnviados,
        long totalExitosos,
        long totalRechazados
) {
}
