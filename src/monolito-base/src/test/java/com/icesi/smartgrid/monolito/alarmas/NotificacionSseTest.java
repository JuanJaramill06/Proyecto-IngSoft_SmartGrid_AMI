package com.icesi.smartgrid.monolito.alarmas;

import com.icesi.smartgrid.monolito.BaseDatosEmbebida;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-04-1 y RF-11 con un servidor HTTP real: un operador conectado por SSE ve la alarma de su
 * zona en cuanto la ingesta la guarda, y no ve la de otra zona.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NotificacionSseTest {

    private static final String CLAVE_MEDIDORES = "clave-medidores-prueba";

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
        propiedades.add("SMARTGRID_CLAVE_MEDIDORES", () -> CLAVE_MEDIDORES);
    }

    @LocalServerPort
    private int puerto;

    @Autowired
    private AlarmaSujeto sujeto;

    private final HttpClient http = HttpClient.newHttpClient();

    private URI uri(String ruta) {
        return URI.create("http://localhost:" + puerto + ruta);
    }

    private int enviarCritico(String meter, String trafo, String ts) throws Exception {
        String cuerpo = """
                {"meter_id":"%s","transformer_id":"%s","timestamp":"%s","voltage_rms":0,
                 "active_power":0,"cumulative_kwh":10,"event_code":"TAMPER_ALARM"}""".formatted(meter, trafo, ts);
        return http.send(HttpRequest.newBuilder(uri("/api/datagramas"))
                        .header("Content-Type", "application/json")
                        .header("X-Device-Key", CLAVE_MEDIDORES)
                        .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** Inserta un OPERADOR y devuelve su token (ProxyProteccionApi exige sesion en /api/alarmas, RF-31). */
    private String tokenOperador() throws Exception {
        BaseDatosEmbebida.ejecutar("INSERT INTO usuario (nombre, hash_clave, rol) VALUES ('op-sse', '"
                + new BCryptPasswordEncoder().encode("clave-segura") + "', 'OPERADOR')");
        String cuerpo = http.send(HttpRequest.newBuilder(uri("/api/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"nombre\":\"op-sse\",\"clave\":\"clave-segura\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).body();
        return cuerpo.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void elOperadorVeLaAlarmaDeSuZonaEnTiempoReal() throws Exception {
        String token = tokenOperador();
        int antes = sujeto.cantidadObservadores();
        CompletableFuture<HttpResponse<Stream<String>>> suscripcion = http.sendAsync(
                HttpRequest.newBuilder(uri("/api/alarmas/stream?circuitos=MT-02"))
                        .header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(30)).build(),
                HttpResponse.BodyHandlers.ofLines());
        esperarHasta(() -> sujeto.cantidadObservadores() > antes);

        long inicio = System.nanoTime();
        assertEquals(202, enviarCritico("SM-0301", "T-101", "2025-11-01T10:00:00Z"));   // MT-01: no le llega
        assertEquals(202, enviarCritico("SM-0302", "T-201", "2025-11-01T10:00:00Z"));   // MT-02: si

        String datos = CompletableFuture.supplyAsync(() -> {
            try {
                Iterator<String> lineas = suscripcion.get(10, TimeUnit.SECONDS).body().iterator();
                while (lineas.hasNext()) {
                    String linea = lineas.next();
                    if (linea.startsWith("data:")) {
                        return linea.substring(5);
                    }
                }
                return null;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).get(10, TimeUnit.SECONDS);
        long milisegundos = (System.nanoTime() - inicio) / 1_000_000;

        assertTrue(datos.contains("\"meter_id\":\"SM-0302\""), "la primera alarma recibida es la de MT-02: " + datos);
        assertTrue(datos.contains("\"circuito_id\":\"MT-02\""));
        assertTrue(datos.contains("\"event_code\":\"TAMPER_ALARM\""));
        assertTrue(milisegundos < 5_000, "notificacion en " + milisegundos + " ms");
        suscripcion.cancel(true);
    }

    private static void esperarHasta(java.util.function.BooleanSupplier condicion) throws InterruptedException {
        long limite = System.currentTimeMillis() + 10_000;
        while (!condicion.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("la suscripcion SSE no se registro a tiempo");
            }
            Thread.sleep(50);
        }
    }
}
