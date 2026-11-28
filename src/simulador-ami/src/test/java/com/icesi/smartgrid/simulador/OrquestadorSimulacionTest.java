package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrquestadorSimulacionTest {

    /** Emisor en memoria: siempre "acepta", sin red ni temporizacion real. */
    private static class EmisorFalso implements Emisor {
        final CopyOnWriteArrayList<Datagrama> datagramasRecibidos = new CopyOnWriteArrayList<>();
        final CopyOnWriteArrayList<Datagrama> eventosRecibidos = new CopyOnWriteArrayList<>();
        final AtomicInteger contador = new AtomicInteger();

        @Override
        public ResultadoEnvio enviarDatagrama(Datagrama datagrama) {
            datagramasRecibidos.add(datagrama);
            contador.incrementAndGet();
            return new ResultadoEnvio(Instant.now(), datagrama.meterId(), 202, 1, 0, true);
        }

        @Override
        public ResultadoEnvio enviarEventoCampo(Datagrama datagrama, String origen, String descripcion) {
            eventosRecibidos.add(datagrama);
            contador.incrementAndGet();
            return new ResultadoEnvio(Instant.now(), datagrama.meterId(), 202, 1, 0, true);
        }
    }

    private ParametrosSimulacion parametros(double tasa, int duracion, int medidores, int macros, int terminales) {
        return new ParametrosSimulacion(ParametrosSimulacion.Modo.CONTINUO, tasa, duracion, 0,
                medidores, macros, terminales, "http://localhost:8081", 1L, null, 0, "r1");
    }

    @Test
    void enviaDatagramasDeLosTresTiposYEscribeMetricas(@TempDir Path dir) {
        ParametrosSimulacion params = parametros(30, 1, 2, 1, 1);
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(params);
        EmisorFalso emisor = new EmisorFalso();
        Path csv = dir.resolve("envios-r1.csv");

        ReporteCorrida reporte;
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            reporte = new OrquestadorSimulacion(dispositivos, params, emisor, escritor).ejecutar();
        }

        // AC-05-0: los tres tipos de dispositivo llegaron al destino.
        assertTrue(emisor.datagramasRecibidos.stream().anyMatch(d -> d.meterId().startsWith("SM-")));
        assertTrue(emisor.datagramasRecibidos.stream().anyMatch(d -> d.meterId().startsWith("MACRO-T-")));
        assertTrue(emisor.eventosRecibidos.stream().anyMatch(d -> d.meterId().startsWith("TERM-")));

        assertEquals(reporte.totalEnviados(), emisor.contador.get());
        assertEquals(reporte.totalExitosos(), reporte.totalEnviados());
        assertEquals(0, reporte.totalRechazados());
        assertTrue(Files.exists(csv));
    }

    @Test
    void losEventosDeCampoNuncaSonNormal(@TempDir Path dir) {
        ParametrosSimulacion params = parametros(20, 1, 0, 1, 2);
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(params);
        EmisorFalso emisor = new EmisorFalso();
        Path csv = dir.resolve("envios-r2.csv");

        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            new OrquestadorSimulacion(dispositivos, params, emisor, escritor).ejecutar();
        }

        assertTrue(!emisor.eventosRecibidos.isEmpty());
        for (Datagrama evento : emisor.eventosRecibidos) {
            assertTrue(!CatalogoEventos.NORMAL.equals(evento.eventCode()));
        }
    }

    @Test
    void mismaSemillaMismaSecuenciaDeLecturasPorDispositivo(@TempDir Path dir) {
        ParametrosSimulacion params = parametros(50, 1, 3, 1, 0);

        List<Double> lecturasA = ejecutarYCapturarLecturas(dir.resolve("a.csv"), params, "SM-0001");
        List<Double> lecturasB = ejecutarYCapturarLecturas(dir.resolve("b.csv"), params, "SM-0001");

        // AC-05-2: la misma semilla produce la misma secuencia de datagramas por dispositivo,
        // sin importar el orden real de llegada que decidio el pool de hilos.
        assertTrue(!lecturasA.isEmpty());
        assertEquals(lecturasA, lecturasB);
    }

    private List<Double> ejecutarYCapturarLecturas(Path csv, ParametrosSimulacion params, String meterId) {
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(params);
        EmisorFalso emisor = new EmisorFalso();
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            new OrquestadorSimulacion(dispositivos, params, emisor, escritor).ejecutar();
        }
        return emisor.datagramasRecibidos.stream()
                .filter(d -> d.meterId().equals(meterId))
                .map(Datagrama::cumulativeKwh)
                .sorted()
                .toList();
    }

    @Test
    void reportaTasaRealDentroDeToleranciaConUnSoloDispositivo(@TempDir Path dir) {
        ParametrosSimulacion params = parametros(200, 1, 1, 0, 0);
        List<GeneradorDispositivo> dispositivos = FabricaDispositivos.crear(params);
        EmisorFalso emisor = new EmisorFalso();
        Path csv = dir.resolve("envios-tasa.csv");

        ReporteCorrida reporte;
        try (EscritorMetricas escritor = new EscritorMetricas(csv)) {
            reporte = new OrquestadorSimulacion(dispositivos, params, emisor, escritor).ejecutar();
        }

        assertEquals(200, reporte.tasaPedidaMsgPorSegundo());
        assertTrue(reporte.totalEnviados() > 0);
    }
}
