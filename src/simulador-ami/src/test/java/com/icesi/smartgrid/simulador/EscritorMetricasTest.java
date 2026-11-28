package com.icesi.smartgrid.simulador;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EscritorMetricasTest {

    @Test
    void escribeEncabezadoYFilas(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("metricas/envios-r1.csv");
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            escritor.registrar(new ResultadoEnvio(Instant.parse("2025-01-01T00:00:00Z"), "SM-0001", 202, 12, 0, true));
            escritor.registrar(new ResultadoEnvio(Instant.parse("2025-01-01T00:00:01Z"), "SM-0002", 400, 5, 0, false));
        }

        List<String> lineas = Files.readAllLines(csv);
        assertEquals(3, lineas.size());
        assertEquals("t_envio,meter_id,codigo_respuesta,latencia_ms,reintentos,exito", lineas.get(0));
        assertTrue(lineas.get(1).contains("SM-0001") && lineas.get(1).contains("202") && lineas.get(1).endsWith("true"));
        assertTrue(lineas.get(2).contains("SM-0002") && lineas.get(2).contains("400") && lineas.get(2).endsWith("false"));
    }

    @Test
    void incluyeRechazosYFallasSinRespuesta(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("envios-r2.csv");
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            escritor.registrar(new ResultadoEnvio(Instant.now(), "SM-0001", 503, 100, 5, false));
            escritor.registrar(new ResultadoEnvio(Instant.now(), "SM-0001", 0, 200, 5, false));
        }
        List<String> lineas = Files.readAllLines(csv);
        assertEquals(3, lineas.size());
    }

    @Test
    void creaElDirectorioDeMetricasSiNoExiste(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("no-existe-todavia/envios-r3.csv");
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            escritor.registrar(new ResultadoEnvio(Instant.now(), "SM-0001", 202, 1, 0, true));
        }
        assertTrue(Files.exists(csv));
    }

    @Test
    void sincronizaEscriturasConcurrentesSinPerderFilas(@TempDir Path dir) throws Exception {
        Path csv = dir.resolve("envios-concurrente.csv");
        int hilos = 8;
        int filasPorHilo = 50;
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            ExecutorService pool = Executors.newFixedThreadPool(hilos);
            CountDownLatch listo = new CountDownLatch(hilos);
            for (int h = 0; h < hilos; h++) {
                pool.submit(() -> {
                    for (int i = 0; i < filasPorHilo; i++) {
                        escritor.registrar(new ResultadoEnvio(Instant.now(), "SM-0001", 202, i, 0, true));
                    }
                    listo.countDown();
                });
            }
            listo.await();
            pool.shutdown();
        }
        List<String> lineas = Files.readAllLines(csv);
        assertEquals(1 + hilos * filasPorHilo, lineas.size());
    }
}
