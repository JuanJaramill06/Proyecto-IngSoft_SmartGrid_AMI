package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngestaPrx;
import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Thread Pool del receptor (13 §7): cola acotada, rechazo 503 y hilos fijos (AC-13-7). */
class PoolValidacionTest {

    private static final Datagrama D = new Datagrama("SM-0001", "T-101", "2025-03-15T09:59:30Z", 120, 0.8, 1, "NORMAL");

    /** Ingesta que se queda "procesando" hasta que la prueba la suelte. */
    private static final class IngestaBloqueada implements Ingesta {
        final CountDownLatch soltar = new CountDownLatch(1);

        @Override
        public Respuesta enviarDatagrama(String clave, Datagrama datagrama) {
            try {
                soltar.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new Respuesta(202, true, false, new String[0]);
        }

        @Override
        public Respuesta enviarEvento(String clave, Datagrama evento, String origen, String descripcion) {
            return enviarDatagrama(clave, evento);
        }
    }

    @Test
    void conLaColaLlenaRespondeAlInstante503YLosHilosNoCrecen() throws Exception {
        IngestaBloqueada lenta = new IngestaBloqueada();
        try (PoolValidacion pool = new PoolValidacion(lenta, 2, 3)) {
            List<CompletableFuture<Respuesta>> enviadas = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                enviadas.add(pool.enviarDatagrama("k", D));
            }

            // 2 procesando + 3 en cola = 5 aceptadas; las otras 15 se rechazan YA, sin esperar.
            long rechazadasYa = enviadas.stream().filter(f -> f.isDone() && f.join().codigo == 503).count();
            assertEquals(15, rechazadasYa);
            assertEquals(15, pool.rechazados());
            assertEquals(2, pool.hilos(), "pool fijo: no crece con la rafaga");
            assertEquals(3, pool.enCola());

            lenta.soltar.countDown();
            long aceptadas = 0;
            for (CompletableFuture<Respuesta> f : enviadas) {
                if (f.get(5, TimeUnit.SECONDS).codigo == 202) {
                    aceptadas++;
                }
            }
            assertEquals(5, aceptadas);
            assertEquals(2, pool.hilos());
        }
    }

    @Test
    void porIceElReceptorAtiendeConDespachoAsincrono() {
        // Cadena real sin IceStorm: ICE (AMD) -> ReceptorIce -> Pool -> Proxy -> respuesta.
        Ingesta eco = new Ingesta() {
            @Override
            public Respuesta enviarDatagrama(String clave, Datagrama d) {
                return new Respuesta(202, true, false, new String[]{d.meterId});
            }

            @Override
            public Respuesta enviarEvento(String clave, Datagrama e, String origen, String descripcion) {
                return new Respuesta(202, true, true, new String[]{origen});
            }
        };
        ClavesDispositivo claves = new ClavesDispositivo(
                java.util.Map.of(com.icesi.smartgrid.nucleo.dominio.TipoDispositivo.SMART_METER, "clave-sm"), null);
        try (Communicator servidor = Util.initialize(); Communicator cliente = Util.initialize();
             PoolValidacion pool = new PoolValidacion(new ProxyProteccionIngesta(eco, claves), 2, 100)) {
            ObjectAdapter adapter = servidor.createObjectAdapterWithEndpoints("ReceptorAdapter", "tcp -h 127.0.0.1 -p 0");
            String proxy = adapter.add(new ReceptorIce(pool), Util.stringToIdentity(ReceptorIce.IDENTIDAD)).toString();
            adapter.activate();
            ServicioIngestaPrx receptor = ServicioIngestaPrx.checkedCast(cliente.stringToProxy(proxy));

            Respuesta aceptada = receptor.enviarDatagrama("clave-sm", D);
            Respuesta sinClave = receptor.enviarDatagrama("otra", D);

            assertEquals(202, aceptada.codigo);
            assertEquals("SM-0001", aceptada.motivos[0]);
            assertEquals(401, sinClave.codigo);
            assertTrue(proxy.startsWith(ReceptorIce.IDENTIDAD));
        }
    }
}
