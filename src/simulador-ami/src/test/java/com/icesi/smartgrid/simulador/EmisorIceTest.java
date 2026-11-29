package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngesta;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** El emisor ICE del simulador (D-26) contra un servant ICE real en un adapter local. */
class EmisorIceTest {

    private Communicator servidor;
    private String proxy;
    private final List<String> recibidos = new CopyOnWriteArrayList<>();
    private final AtomicInteger saturadoLasPrimeras = new AtomicInteger();

    @BeforeEach
    void arrancar() {
        servidor = Util.initialize();
        ObjectAdapter adapter = servidor.createObjectAdapterWithEndpoints("Prueba", "tcp -h 127.0.0.1 -p 0");
        proxy = adapter.add(new ServicioIngesta() {
            @Override
            public CompletionStage<Respuesta> enviarDatagramaAsync(String clave, Datagrama d, Current c) {
                if (saturadoLasPrimeras.getAndDecrement() > 0) {
                    return CompletableFuture.completedFuture(new Respuesta(503, false, false, new String[0]));
                }
                if (!"clave-sm".equals(clave)) {
                    return CompletableFuture.completedFuture(new Respuesta(401, false, false, new String[0]));
                }
                recibidos.add(d.meterId + "|" + d.transformerId + "|" + d.eventCode + "|" + d.timestamp);
                return CompletableFuture.completedFuture(new Respuesta(202, true, false, new String[0]));
            }

            @Override
            public CompletionStage<Respuesta> enviarEventoAsync(String clave, Datagrama d, String origen,
                                                               String descripcion, Current c) {
                recibidos.add("EVENTO|" + origen + "|" + d.eventCode);
                return CompletableFuture.completedFuture(new Respuesta(202, true, true, new String[0]));
            }
        }, Util.stringToIdentity("receptor-datagramas")).toString();
        adapter.activate();
    }

    @AfterEach
    void detener() {
        servidor.destroy();
    }

    private static com.icesi.smartgrid.nucleo.dominio.Datagrama lectura(String meter, String evento) {
        return com.icesi.smartgrid.nucleo.dominio.Datagrama.deContrato(meter, "T-101",
                Instant.parse("2025-03-15T10:00:00Z"), 120, 0.8, 4411.13, evento);
    }

    @Test
    void enviaElDatagramaPorIceConLaClaveDeSuTipo() {
        try (EmisorIce emisor = EmisorIce.directo(proxy, 3, 1, Map.of(TipoDispositivo.SMART_METER, "clave-sm"))) {
            ResultadoEnvio r = emisor.enviarDatagrama(lectura("SM-0001", "NORMAL"));
            assertTrue(r.exito());
            assertEquals(202, r.codigoRespuesta());
            assertEquals(List.of("SM-0001|T-101|NORMAL|2025-03-15T10:00:00Z"), recibidos);
        }
    }

    @Test
    void reintentaMientrasElReceptorEstaSaturadoYNoReintentaUnRechazo() {
        saturadoLasPrimeras.set(2);
        try (EmisorIce emisor = EmisorIce.directo(proxy, 5, 1, Map.of(TipoDispositivo.SMART_METER, "clave-sm"))) {
            ResultadoEnvio ok = emisor.enviarDatagrama(lectura("SM-0001", "NORMAL"));
            assertTrue(ok.exito());
            assertEquals(2, ok.reintentos(), "dos 503 y luego 202");
        }
        try (EmisorIce sinClave = EmisorIce.directo(proxy, 5, 1, Map.of())) {
            ResultadoEnvio rechazo = sinClave.enviarDatagrama(lectura("SM-0001", "NORMAL"));
            assertFalse(rechazo.exito());
            assertEquals(401, rechazo.codigoRespuesta());
            assertEquals(0, rechazo.reintentos(), "un 401 es definitivo");
        }
    }

    @Test
    void sinReceptorAgotaLosReintentosYReportaCodigoCero() {
        servidor.destroy();
        try (EmisorIce emisor = EmisorIce.directo(proxy, 2, 1, Map.of())) {
            ResultadoEnvio r = emisor.enviarDatagrama(lectura("SM-0001", "NORMAL"));
            assertFalse(r.exito());
            assertEquals(0, r.codigoRespuesta());
            assertEquals(2, r.reintentos());
        }
    }

    @Test
    void losEventosDeCampoVanPorEnviarEvento() {
        try (EmisorIce emisor = EmisorIce.directo(proxy, 1, 1, Map.of())) {
            assertTrue(emisor.enviarEventoCampo(lectura("TERM-001", "TAMPER_ALARM"), "TERMINAL", "x").exito());
            assertEquals(List.of("EVENTO|TERMINAL|TAMPER_ALARM"), recibidos);
        }
    }

    @Test
    void elDestinoDebeSerIce() {
        assertTrue(EmisorIce.esIce("ice:SmartGridIceGrid/Locator:tcp -h 127.0.0.1 -p 14061"));
        assertFalse(EmisorIce.esIce("http://localhost:8080"));
        assertThrows(IllegalArgumentException.class, () -> new EmisorIce("http://x", new RedInestable(0, 0, 1), 1, 1,
                Map.of(), null));
    }
}
