package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClienteEnvioTest {

    private HttpServer servidor;

    @AfterEach
    void apagarServidor() {
        if (servidor != null) {
            servidor.stop(0);
        }
    }

    private Datagrama datagrama() {
        return Datagrama.deContrato("SM-0001", "T-101", Instant.parse("2025-01-01T00:00:00Z"),
                119.6, 0.8, 100.0, CatalogoEventos.NORMAL);
    }

    /** Arranca un servidor que responde, en orden, los codigos de {@code codigos} para cada POST. */
    private int iniciarServidor(List<Integer> codigos) throws IOException {
        AtomicInteger indice = new AtomicInteger(0);
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/datagramas", intercambio -> {
            intercambio.getRequestBody().readAllBytes();
            int i = Math.min(indice.getAndIncrement(), codigos.size() - 1);
            intercambio.sendResponseHeaders(codigos.get(i), -1);
            intercambio.close();
        });
        servidor.start();
        return servidor.getAddress().getPort();
    }

    @Test
    void exitoAlPrimerIntento() throws IOException {
        int puerto = iniciarServidor(List.of(202));
        ClienteEnvio cliente = new ClienteEnvio("http://127.0.0.1:" + puerto,
                new RedInestable(0, 0, 1), 5, 5);

        ResultadoEnvio resultado = cliente.enviarDatagrama(datagrama());

        assertTrue(resultado.exito());
        assertEquals(202, resultado.codigoRespuesta());
        assertEquals(0, resultado.reintentos());
    }

    @Test
    void reintentaEn503YLuegoTieneExito() throws IOException {
        int puerto = iniciarServidor(List.of(503, 503, 202));
        ClienteEnvio cliente = new ClienteEnvio("http://127.0.0.1:" + puerto,
                new RedInestable(0, 0, 1), 5, 5);

        ResultadoEnvio resultado = cliente.enviarDatagrama(datagrama());

        assertTrue(resultado.exito());
        assertEquals(202, resultado.codigoRespuesta());
        assertEquals(2, resultado.reintentos());
    }

    @Test
    void unRechazo400NoSeReintenta() throws IOException {
        int puerto = iniciarServidor(List.of(400, 202));
        ClienteEnvio cliente = new ClienteEnvio("http://127.0.0.1:" + puerto,
                new RedInestable(0, 0, 1), 5, 5);

        ResultadoEnvio resultado = cliente.enviarDatagrama(datagrama());

        assertFalse(resultado.exito());
        assertEquals(400, resultado.codigoRespuesta());
        assertEquals(0, resultado.reintentos());
    }

    @Test
    void agotaReintentosYQuedaConFalla() throws IOException {
        int puerto = iniciarServidor(List.of(503));
        ClienteEnvio cliente = new ClienteEnvio("http://127.0.0.1:" + puerto,
                new RedInestable(0, 0, 1), 2, 5);

        ResultadoEnvio resultado = cliente.enviarDatagrama(datagrama());

        assertFalse(resultado.exito());
        assertEquals(503, resultado.codigoRespuesta());
        assertEquals(2, resultado.reintentos());
    }

    @Test
    void sinServidorDaCodigoCeroTrasAgotarReintentos() {
        ClienteEnvio cliente = new ClienteEnvio("http://127.0.0.1:1",
                new RedInestable(0, 0, 1), 1, 5);

        ResultadoEnvio resultado = cliente.enviarDatagrama(datagrama());

        assertFalse(resultado.exito());
        assertEquals(0, resultado.codigoRespuesta());
        assertEquals(1, resultado.reintentos());
    }

    @Test
    void eventoDeCampoLlegaAlEndpointDeEventos() throws IOException {
        AtomicInteger llegadas = new AtomicInteger(0);
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/eventos", intercambio -> {
            intercambio.getRequestBody().readAllBytes();
            llegadas.incrementAndGet();
            intercambio.sendResponseHeaders(202, -1);
            intercambio.close();
        });
        servidor.start();
        ClienteEnvio cliente = new ClienteEnvio("http://127.0.0.1:" + servidor.getAddress().getPort(),
                new RedInestable(0, 0, 1), 5, 5);

        ResultadoEnvio resultado = cliente.enviarEventoCampo(
                datagrama().enriquecido(null, null), "TERMINAL", "sello roto");

        assertTrue(resultado.exito());
        assertEquals(1, llegadas.get());
    }
}
