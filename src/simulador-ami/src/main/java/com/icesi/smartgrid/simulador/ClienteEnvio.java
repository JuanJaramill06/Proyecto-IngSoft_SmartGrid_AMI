package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

public class ClienteEnvio implements Emisor {

    private static final int HTTP_ACEPTADO = 202;
    private static final int HTTP_INVALIDO = 400;

    static final Duration TIMEOUT_PETICION = Duration.ofSeconds(10);

    private final HttpClient http;
    private final URI destinoBase;
    private final RedInestable redInestable;
    private final int maxReintentos;
    private final long backoffBaseMs;
    private final Map<TipoDispositivo, String> clavesPorTipo;
    private final String claveCuadrillas;

    public ClienteEnvio(String destino, RedInestable redInestable, int maxReintentos, long backoffBaseMs) {
        this(destino, redInestable, maxReintentos, backoffBaseMs, Map.of(), null);
    }

    public ClienteEnvio(String destino, RedInestable redInestable, int maxReintentos, long backoffBaseMs,
                        Map<TipoDispositivo, String> clavesPorTipo, String claveCuadrillas) {
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        this.destinoBase = URI.create(destino);
        this.redInestable = redInestable;
        this.maxReintentos = maxReintentos;
        this.backoffBaseMs = backoffBaseMs;
        this.clavesPorTipo = clavesPorTipo == null ? Map.of() : Map.copyOf(clavesPorTipo);
        this.claveCuadrillas = claveCuadrillas;
    }

    public ClienteEnvio(String destino) {
        this(destino, new RedInestable(0, 0, 1), 5, 50);
    }

    @Override
    public ResultadoEnvio enviarDatagrama(Datagrama datagrama) {
        return enviarConReintentos("/api/datagramas", JsonContrato.deDatagrama(datagrama), datagrama.meterId(),
                claveParaMeter(datagrama.meterId()));
    }

    @Override
    public ResultadoEnvio enviarEventoCampo(Datagrama datagrama, String origen, String descripcion) {
        String cuerpo = JsonContrato.deEventoCampo(datagrama, origen, descripcion);
        String clave = "CUADRILLA".equals(origen) ? claveCuadrillas : claveParaMeter(datagrama.meterId());
        return enviarConReintentos("/api/eventos", cuerpo, datagrama.meterId(), clave);
    }

    private String claveParaMeter(String meterId) {
        TipoDispositivo tipo = TipoDispositivo.deducir(meterId);
        return tipo == null ? null : clavesPorTipo.get(tipo);
    }

    private ResultadoEnvio enviarConReintentos(String ruta, String cuerpoJson, String meterId, String clave) {
        Instant tEnvio = Instant.now();
        long inicioNanos = System.nanoTime();
        int intento = 0;
        int ultimoCodigo = 0;

        while (true) {
            try {
                redInestable.antesDeEnviar();
                ultimoCodigo = enviarUnaVez(ruta, cuerpoJson, clave);
                if (ultimoCodigo == HTTP_ACEPTADO || ultimoCodigo == HTTP_INVALIDO) {
                    break;
                }
            } catch (IOException | InterruptedException fallaTransitoria) {
                ultimoCodigo = 0;
            }
            if (intento >= maxReintentos) {
                break;
            }
            intento++;
            dormirBackoff(intento);
        }

        long latenciaMs = (System.nanoTime() - inicioNanos) / 1_000_000;
        return new ResultadoEnvio(tEnvio, meterId, ultimoCodigo, latenciaMs, intento, ultimoCodigo == HTTP_ACEPTADO);
    }

    private int enviarUnaVez(String ruta, String cuerpoJson, String clave) throws IOException, InterruptedException {
        HttpRequest.Builder peticion = HttpRequest.newBuilder(destinoBase.resolve(ruta))
                .header("Content-Type", "application/json")
                .timeout(TIMEOUT_PETICION);
        if (clave != null) {
            peticion.header("X-Device-Key", clave);
        }
        HttpResponse<Void> respuesta = http.send(peticion.POST(HttpRequest.BodyPublishers.ofString(cuerpoJson)).build(),
                HttpResponse.BodyHandlers.discarding());
        return respuesta.statusCode();
    }

    private void dormirBackoff(int intento) {
        try {
            Thread.sleep(backoffBaseMs * (1L << Math.min(intento, 10)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
