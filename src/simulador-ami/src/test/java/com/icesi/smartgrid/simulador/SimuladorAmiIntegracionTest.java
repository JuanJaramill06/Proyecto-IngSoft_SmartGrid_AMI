package com.icesi.smartgrid.simulador;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Corrida completa (CLI -> dispositivos -> HTTP -> metricas) contra un servidor embebido que
 * imita el contrato del monolito (RF-04: 202 siempre, como si la red y la base estuvieran
 * sanas). Cubre las cuatro AC de docs/specs/05-simulador.md en una sola corrida chica.
 */
class SimuladorAmiIntegracionTest {

    private HttpServer servidor;
    private final AtomicInteger datagramas = new AtomicInteger();
    private final AtomicInteger eventos = new AtomicInteger();
    private final List<String> meterIdsVistos = new java.util.concurrent.CopyOnWriteArrayList<>();

    private String iniciarServidorFalso() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/datagramas", intercambio -> {
            registrarMeterIdDelCuerpo(intercambio);
            datagramas.incrementAndGet();
            intercambio.sendResponseHeaders(202, -1);
            intercambio.close();
        });
        servidor.createContext("/api/eventos", intercambio -> {
            registrarMeterIdDelCuerpo(intercambio);
            eventos.incrementAndGet();
            intercambio.sendResponseHeaders(202, -1);
            intercambio.close();
        });
        servidor.start();
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    private void registrarMeterIdDelCuerpo(HttpExchange intercambio) throws IOException {
        String cuerpo = new String(intercambio.getRequestBody().readAllBytes());
        int inicio = cuerpo.indexOf("\"meter_id\":\"") + 12;
        int fin = cuerpo.indexOf('"', inicio);
        meterIdsVistos.add(cuerpo.substring(inicio, fin));
    }

    @AfterEach
    void apagarServidor() {
        if (servidor != null) {
            servidor.stop(0);
        }
    }

    @Test
    void corridaCompletaLlegaConLosTresTiposYDejaMetricasDeTodo(@TempDir Path dir) throws IOException {
        String destino = iniciarServidorFalso();
        ParametrosSimulacion parametros = new ParametrosSimulacion(
                ParametrosSimulacion.Modo.CONTINUO, 20, 2, 0.2,
                2, 1, 1, destino, 123L, null, 0, "integracion");
        ClienteEnvio cliente = new ClienteEnvio(destino, new RedInestable(0, 0, 1), 5, 10);
        Path rutaMetricas = dir.resolve("envios-integracion.csv");

        ReporteCorrida reporte = SimuladorAmi.ejecutar(parametros, cliente, rutaMetricas);

        // AC-05-0: los tres tipos de dispositivo llegaron al destino.
        assertTrue(meterIdsVistos.stream().anyMatch(id -> id.startsWith("SM-")));
        assertTrue(meterIdsVistos.stream().anyMatch(id -> id.startsWith("MACRO-T-")));
        assertTrue(meterIdsVistos.stream().anyMatch(id -> id.startsWith("TERM-")));
        assertTrue(eventos.get() > 0, "la terminal debio mandar al menos un evento de campo");

        // AC-05-1: la tasa real se reporta y, con un servidor sano, cae dentro del margen.
        assertTrue(reporte.dentroDeTolerancia(),
                "tasa pedida=" + reporte.tasaPedidaMsgPorSegundo() + " real=" + reporte.tasaRealMsgPorSegundo());

        // AC-05-3: el CSV tiene una fila por cada envio (todos exitosos aqui), mas el encabezado.
        List<String> lineas = Files.readAllLines(rutaMetricas);
        assertEquals(1 + reporte.totalEnviados(), lineas.size());
        assertEquals(reporte.totalEnviados(), datagramas.get() + eventos.get());
    }

    @Test
    void mismaSemillaMismaCantidadDeDatagramasPorTipo(@TempDir Path dir) throws IOException {
        String destino = iniciarServidorFalso();
        ParametrosSimulacion parametros = new ParametrosSimulacion(
                ParametrosSimulacion.Modo.CONTINUO, 30, 1, 0,
                2, 1, 0, destino, 999L, null, 0, "repetible");
        ClienteEnvio cliente = new ClienteEnvio(destino, new RedInestable(0, 0, 1), 5, 10);

        ReporteCorrida corridaA = SimuladorAmi.ejecutar(parametros, cliente, dir.resolve("a.csv"));
        long enviadosA = corridaA.totalEnviados();
        datagramas.set(0);
        eventos.set(0);
        meterIdsVistos.clear();

        ReporteCorrida corridaB = SimuladorAmi.ejecutar(parametros, cliente, dir.resolve("b.csv"));

        // AC-05-2: misma semilla, mismos parametros -> mismo volumen total de datagramas.
        assertEquals(enviadosA, corridaB.totalEnviados());
    }
}
