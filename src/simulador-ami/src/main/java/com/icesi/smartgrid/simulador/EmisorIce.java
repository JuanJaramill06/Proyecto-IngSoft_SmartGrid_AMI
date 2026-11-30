package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngestaPrx;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.LocalException;
import com.zeroc.Ice.Util;

import java.time.Instant;
import java.util.Map;

public class EmisorIce implements Emisor, AutoCloseable {

    public static final String PREFIJO = "ice:";
    private static final int ACEPTADO = 202;
    private static final int INVALIDO = 400;
    private static final int NO_AUTORIZADO = 401;

    private final Communicator ice;
    private final ServicioIngestaPrx receptor;
    private final RedInestable redInestable;
    private final int maxReintentos;
    private final long backoffBaseMs;
    private final Map<TipoDispositivo, String> clavesPorTipo;
    private final String claveCuadrillas;

    public EmisorIce(String destino, RedInestable redInestable, int maxReintentos, long backoffBaseMs,
                     Map<TipoDispositivo, String> clavesPorTipo, String claveCuadrillas) {
        this(locatorDe(destino), "receptor-datagramas", redInestable, maxReintentos, backoffBaseMs, clavesPorTipo,
                claveCuadrillas);
    }

    static EmisorIce directo(String proxy, int maxReintentos, long backoffBaseMs, Map<TipoDispositivo, String> claves) {
        return new EmisorIce(null, proxy, new RedInestable(0, 0, 1), maxReintentos, backoffBaseMs, claves, null);
    }

    private static String locatorDe(String destino) {
        if (!esIce(destino)) {
            throw new IllegalArgumentException("el destino ICE debe empezar por " + PREFIJO + ": " + destino);
        }
        return destino.substring(PREFIJO.length()).trim();
    }

    private EmisorIce(String locator, String proxy, RedInestable redInestable, int maxReintentos, long backoffBaseMs,
                      Map<TipoDispositivo, String> clavesPorTipo, String claveCuadrillas) {
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties();
        if (locator != null) {
            datos.properties.setProperty("Ice.Default.Locator", locator);
        }
        datos.properties.setProperty("Ice.ThreadPool.Client.SizeMax", "16");
        this.ice = Util.initialize(datos);
        this.receptor = ServicioIngestaPrx.uncheckedCast(ice.stringToProxy(proxy)
                .ice_connectionCached(false)
                .ice_invocationTimeout((int) ClienteEnvio.TIMEOUT_PETICION.toMillis()));
        this.redInestable = redInestable;
        this.maxReintentos = maxReintentos;
        this.backoffBaseMs = backoffBaseMs;
        this.clavesPorTipo = clavesPorTipo == null ? Map.of() : Map.copyOf(clavesPorTipo);
        this.claveCuadrillas = claveCuadrillas;
    }

    public static boolean esIce(String destino) {
        return destino != null && destino.startsWith(PREFIJO);
    }

    @Override
    public ResultadoEnvio enviarDatagrama(Datagrama d) {
        String clave = claveParaMeter(d.meterId());
        return conReintentos(d.meterId(), () -> receptor.enviarDatagrama(clave, aIce(d)));
    }

    @Override
    public ResultadoEnvio enviarEventoCampo(Datagrama d, String origen, String descripcion) {
        String clave = "CUADRILLA".equals(origen) ? claveCuadrillas : claveParaMeter(d.meterId());
        return conReintentos(d.meterId(), () -> receptor.enviarEvento(clave, aIce(d), origen,
                descripcion == null ? "" : descripcion));
    }

    private String claveParaMeter(String meterId) {
        TipoDispositivo tipo = TipoDispositivo.deducir(meterId);
        String clave = tipo == null ? null : clavesPorTipo.get(tipo);
        return clave == null ? "" : clave;
    }

    static com.icesi.smartgrid.distribuido.contrato.Datagrama aIce(Datagrama d) {
        return new com.icesi.smartgrid.distribuido.contrato.Datagrama(d.meterId(), d.transformerId(),
                d.timestamp().toString(), d.voltageRms(), d.activePower(), d.cumulativeKwh(), d.eventCode());
    }

    @FunctionalInterface
    private interface Llamada {
        Respuesta invocar();
    }

    private ResultadoEnvio conReintentos(String meterId, Llamada llamada) {
        Instant tEnvio = Instant.now();
        long inicio = System.nanoTime();
        int intento = 0;
        int codigo = 0;
        while (true) {
            try {
                redInestable.antesDeEnviar();
                codigo = llamada.invocar().codigo;
                if (codigo == ACEPTADO || codigo == INVALIDO || codigo == NO_AUTORIZADO) {
                    break;
                }
            } catch (LocalException | java.io.IOException fallaTransitoria) {
                codigo = 0;
            }
            if (intento >= maxReintentos) {
                break;
            }
            intento++;
            try {
                Thread.sleep(backoffBaseMs * (1L << Math.min(intento, 10)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        long latenciaMs = (System.nanoTime() - inicio) / 1_000_000;
        return new ResultadoEnvio(tEnvio, meterId, codigo, latenciaMs, intento, codigo == ACEPTADO);
    }

    @Override
    public void close() {
        ice.destroy();
    }
}
