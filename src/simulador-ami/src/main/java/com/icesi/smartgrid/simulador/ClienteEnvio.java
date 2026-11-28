package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

/**
 * Envia datagramas y eventos de campo al destino (RF-18) con reintento y backoff exponencial
 * hasta recibir 202 (RF-19d, primer salto de Reliable Messaging): un 400 es un rechazo
 * definitivo del contrato y no se reintenta; un 503 (saturado) o una falla de red si.
 */
public class ClienteEnvio implements Emisor {

    private static final int HTTP_ACEPTADO = 202;
    private static final int HTTP_INVALIDO = 400;

    /**
     * Tope por peticion: sin el, un servidor colgado bloquearia para siempre al hilo que
     * envia. Al vencer cuenta como falla transitoria (se reintenta si corresponde).
     */
    static final Duration TIMEOUT_PETICION = Duration.ofSeconds(10);

    private final HttpClient http;
    private final URI destinoBase;
    private final RedInestable redInestable;
    private final int maxReintentos;
    private final long backoffBaseMs;

    public ClienteEnvio(String destino, RedInestable redInestable, int maxReintentos, long backoffBaseMs) {
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        this.destinoBase = URI.create(destino);
        this.redInestable = redInestable;
        this.maxReintentos = maxReintentos;
        this.backoffBaseMs = backoffBaseMs;
    }

    public ClienteEnvio(String destino) {
        this(destino, new RedInestable(0, 0, 1), 5, 50);
    }

    /** CUC "Transmitir telemetria": medidores y macromedidores. */
    @Override
    public ResultadoEnvio enviarDatagrama(Datagrama datagrama) {
        return enviarConReintentos("/api/datagramas", JsonContrato.deDatagrama(datagrama), datagrama.meterId());
    }

    /** CUC "Registrar evento" desde una terminal de campo (RF-19b). */
    @Override
    public ResultadoEnvio enviarEventoCampo(Datagrama datagrama, String origen, String descripcion) {
        String cuerpo = JsonContrato.deEventoCampo(datagrama, origen, descripcion);
        return enviarConReintentos("/api/eventos", cuerpo, datagrama.meterId());
    }

    private ResultadoEnvio enviarConReintentos(String ruta, String cuerpoJson, String meterId) {
        Instant tEnvio = Instant.now();
        long inicioNanos = System.nanoTime();
        int intento = 0;
        int ultimoCodigo = 0;

        while (true) {
            try {
                redInestable.antesDeEnviar();
                ultimoCodigo = enviarUnaVez(ruta, cuerpoJson);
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

    private int enviarUnaVez(String ruta, String cuerpoJson) throws IOException, InterruptedException {
        HttpRequest peticion = HttpRequest.newBuilder(destinoBase.resolve(ruta))
                .header("Content-Type", "application/json")
                .timeout(TIMEOUT_PETICION)
                .POST(HttpRequest.BodyPublishers.ofString(cuerpoJson))
                .build();
        HttpResponse<Void> respuesta = http.send(peticion, HttpResponse.BodyHandlers.discarding());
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
