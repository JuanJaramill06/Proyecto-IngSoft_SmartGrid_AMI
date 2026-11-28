package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-05-1: la tasa real queda dentro de +-5 % de la pedida aunque el servidor tarde en
 * responder. Antes del {@link Despachador}, la latencia se sumaba al intervalo de cada
 * dispositivo (-7 % a 24 msg/s y -46 % a 2.500 dg/s contra un servidor instantaneo).
 */
class TasaSostenidaTest {

    /** Emisor que tarda {@code latenciaMs} en "responder", como un servidor real. */
    private static final class EmisorLento implements Emisor {
        private final long latenciaMs;
        final AtomicInteger simultaneosMaximo = new AtomicInteger();
        private final AtomicInteger enCurso = new AtomicInteger();

        EmisorLento(long latenciaMs) {
            this.latenciaMs = latenciaMs;
        }

        private ResultadoEnvio responder(Datagrama d) {
            simultaneosMaximo.accumulateAndGet(enCurso.incrementAndGet(), Math::max);
            try {
                Thread.sleep(latenciaMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                enCurso.decrementAndGet();
            }
            return new ResultadoEnvio(Instant.now(), d.meterId(), 202, latenciaMs, 0, true);
        }

        @Override
        public ResultadoEnvio enviarDatagrama(Datagrama datagrama) {
            return responder(datagrama);
        }

        @Override
        public ResultadoEnvio enviarEventoCampo(Datagrama datagrama, String origen, String descripcion) {
            return responder(datagrama);
        }
    }

    private static ReporteCorrida correr(Path dir, double tasa, int duracion, int medidores, int macros,
                                         Emisor emisor) {
        ParametrosSimulacion params = new ParametrosSimulacion(ParametrosSimulacion.Modo.CONTINUO, tasa, duracion, 0,
                medidores, macros, 0, "http://localhost:8081", 7L, null, 0, "tasa");
        try (EscritorMetricas escritor = new EscritorMetricas(dir.resolve("envios-tasa.csv"))) {
            return new OrquestadorSimulacion(FabricaDispositivos.crear(params), params, emisor, escritor).ejecutar();
        }
    }

    @Test
    void laLatenciaDelServidorNoBajaLaTasaOfrecida(@TempDir Path dir) {
        // 11 dispositivos, 1.000 msg/s (~91 por dispositivo) y 20 ms por respuesta: con envio
        // sincrono cada dispositivo no pasaria de 50 msg/s.
        EmisorLento lento = new EmisorLento(20);

        ReporteCorrida reporte = correr(dir, 1000, 2, 10, 1, lento);

        assertTrue(reporte.dentroDeTolerancia(),
                "pedida=" + reporte.tasaPedidaMsgPorSegundo() + " real=" + reporte.tasaRealMsgPorSegundo());
        assertEquals(reporte.totalEnviados(), reporte.totalExitosos());
        assertTrue(lento.simultaneosMaximo.get() > 1, "los envios corren en paralelo");
    }

    @Test
    void conUnServidorInstantaneoTambienSeSostiene(@TempDir Path dir) {
        ReporteCorrida reporte = correr(dir, 24, 3, 10, 1, new EmisorLento(0));

        assertTrue(reporte.dentroDeTolerancia(),
                "pedida=" + reporte.tasaPedidaMsgPorSegundo() + " real=" + reporte.tasaRealMsgPorSegundo());
    }

    @Test
    void laConcurrenciaDebeSerPositiva() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new ParametrosSimulacion(ParametrosSimulacion.Modo.CONTINUO, 10, 1, 0, 1, 1, 0,
                        "http://x", 1L, null, 0, "r", 0));
        assertEquals(ParametrosSimulacion.CONCURRENCIA_POR_DEFECTO,
                ParametrosSimulacion.deArgumentos(new String[0]).concurrencia());
        assertEquals(64, ParametrosSimulacion.deArgumentos(new String[]{"--concurrencia", "64"}).concurrencia());
    }
}
