package com.icesi.smartgrid.simulador;

public final class ProgramadorTasa {

    public static final double TOLERANCIA_TASA = 0.05;

    private ProgramadorTasa() {
    }

    public static long intervaloNanos(double tasaMsgPorSegundo) {
        if (tasaMsgPorSegundo <= 0) {
            throw new IllegalArgumentException("la tasa debe ser mayor que 0");
        }
        return (long) (1_000_000_000L / tasaMsgPorSegundo);
    }

    public static long totalMensajesEsperados(double tasaMsgPorSegundo, int duracionSegundos) {
        return Math.round(tasaMsgPorSegundo * duracionSegundos);
    }

    public static double tasaReal(long mensajesEnviados, long duracionNanos) {
        if (duracionNanos <= 0) {
            throw new IllegalArgumentException("la duracion transcurrida debe ser mayor que 0");
        }
        return mensajesEnviados / (duracionNanos / 1_000_000_000.0);
    }

    public static boolean dentroDeTolerancia(double tasaPedida, double tasaReal) {
        return Math.abs(tasaReal - tasaPedida) / tasaPedida <= TOLERANCIA_TASA;
    }
}
