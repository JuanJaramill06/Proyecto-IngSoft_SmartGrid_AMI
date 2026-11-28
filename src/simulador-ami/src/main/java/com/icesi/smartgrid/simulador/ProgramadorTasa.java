package com.icesi.smartgrid.simulador;

/**
 * Aritmetica de la tasa de envio (RF-14/RF-15, AC-05-1): cuanto hay que esperar entre
 * mensajes para sostener una tasa dada, cuantos mensajes entran en una duracion, y si la
 * tasa realmente alcanzada en una corrida esta dentro del margen pedido. No depende de
 * hilos ni de reloj real para poder probarse de forma determinista.
 */
public final class ProgramadorTasa {

    /** AC-05-1: la tasa real debe caer dentro de +-5 % de la pedida. */
    public static final double TOLERANCIA_TASA = 0.05;

    private ProgramadorTasa() {
    }

    /** Nanosegundos entre envios consecutivos para sostener {@code tasaMsgPorSegundo}. */
    public static long intervaloNanos(double tasaMsgPorSegundo) {
        if (tasaMsgPorSegundo <= 0) {
            throw new IllegalArgumentException("la tasa debe ser mayor que 0");
        }
        return (long) (1_000_000_000L / tasaMsgPorSegundo);
    }

    /** Cuantos mensajes se esperan en total durante {@code duracionSegundos} a esa tasa. */
    public static long totalMensajesEsperados(double tasaMsgPorSegundo, int duracionSegundos) {
        return Math.round(tasaMsgPorSegundo * duracionSegundos);
    }

    /** Tasa real alcanzada: mensajes enviados sobre el tiempo transcurrido. */
    public static double tasaReal(long mensajesEnviados, long duracionNanos) {
        if (duracionNanos <= 0) {
            throw new IllegalArgumentException("la duracion transcurrida debe ser mayor que 0");
        }
        return mensajesEnviados / (duracionNanos / 1_000_000_000.0);
    }

    /** AC-05-1: true si {@code tasaReal} esta a lo sumo {@link #TOLERANCIA_TASA} de la pedida. */
    public static boolean dentroDeTolerancia(double tasaPedida, double tasaReal) {
        return Math.abs(tasaReal - tasaPedida) / tasaPedida <= TOLERANCIA_TASA;
    }
}
