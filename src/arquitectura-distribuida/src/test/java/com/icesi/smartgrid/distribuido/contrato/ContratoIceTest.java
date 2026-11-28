package com.icesi.smartgrid.distribuido.contrato;

import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * El contrato Slice (smartgrid.ice) funciona con el runtime ICE 3.7: un adapter real en TCP
 * local y los proxies generados. Comprueba que el struct Datagrama (contrato R12) y la
 * Respuesta (codigos de RF-04) viajan intactos, twoway y oneway.
 */
class ContratoIceTest {

    private Communicator servidor;
    private Communicator cliente;
    private ObjectAdapter adapter;

    @BeforeEach
    void levantarAdapter() {
        servidor = Util.initialize();
        cliente = Util.initialize();
        // Puerto 0: el sistema operativo elige uno libre.
        adapter = servidor.createObjectAdapterWithEndpoints("Prueba", "tcp -h 127.0.0.1 -p 0");
        adapter.activate();
    }

    @AfterEach
    void apagar() {
        cliente.destroy();
        servidor.destroy();
    }

    private String publicar(com.zeroc.Ice.Object servant, String identidad) {
        return adapter.add(servant, Util.stringToIdentity(identidad)).toString();
    }

    private static Datagrama datagrama() {
        return new Datagrama("SM-0001", "T-101", "2025-01-01T00:00:30", 119.6, 0.863, 4411.13, "NORMAL");
    }

    @Test
    void servicioIngestaIdaYVuelta() {
        ServicioIngesta servant = new ServicioIngesta() {
            @Override
            public java.util.concurrent.CompletionStage<Respuesta> enviarDatagramaAsync(String clave, Datagrama d,
                                                                                      Current actual) {
                boolean valido = "clave-medidores".equals(clave) && d.cumulativeKwh > 0;
                return java.util.concurrent.CompletableFuture.completedFuture(valido
                        ? new Respuesta(202, true, false, new String[0])
                        : new Respuesta(401, false, false, new String[]{"clave de dispositivo invalida"}));
            }

            @Override
            public java.util.concurrent.CompletionStage<Respuesta> enviarEventoAsync(String clave, Datagrama d,
                    String origen, String descripcion, Current actual) {
                return java.util.concurrent.CompletableFuture.completedFuture(
                        new Respuesta(202, true, true, new String[]{origen + ": " + descripcion}));
            }
        };
        ServicioIngestaPrx receptor = ServicioIngestaPrx.checkedCast(
                cliente.stringToProxy(publicar(servant, "receptor-datagramas")));
        assertNotNull(receptor);

        Respuesta aceptada = receptor.enviarDatagrama("clave-medidores", datagrama());
        Respuesta sinClave = receptor.enviarDatagrama("otra", datagrama());
        Respuesta evento = receptor.enviarEvento("clave-terminales", datagrama(), "CUADRILLA", "sello roto");

        assertEquals(202, aceptada.codigo);
        assertTrue(aceptada.nuevo);
        assertEquals(401, sinClave.codigo);
        assertArrayEquals(new String[]{"clave de dispositivo invalida"}, sinClave.motivos);
        assertArrayEquals(new String[]{"CUADRILLA: sello roto"}, evento.motivos);
    }

    @Test
    void elDatagramaViajaSinCambiosDentroDeLecturaValidada() throws InterruptedException {
        BlockingQueue<LecturaValidada> recibidas = new ArrayBlockingQueue<>(1);
        ConsumidorLecturas consumidor = (lectura, actual) -> recibidas.add(lectura);
        // Oneway, como la publicacion en IceStorm: el emisor no espera respuesta (13 §5).
        ConsumidorLecturasPrx proxy = ConsumidorLecturasPrx.uncheckedCast(
                cliente.stringToProxy(publicar(consumidor, "consumidor-lecturas"))).ice_oneway();

        LecturaValidada enviada = new LecturaValidada(datagrama(), "MT-01", "Comuna 2 (Granada / Santa Mónica)",
                "TELEMETRIA", "");
        proxy.lectura(enviada);

        LecturaValidada llegada = recibidas.poll(5, TimeUnit.SECONDS);
        assertNotNull(llegada, "la lectura oneway debio llegar");
        assertEquals(enviada, llegada);
        assertEquals(4411.13, llegada.datagrama.cumulativeKwh);
        assertEquals("Comuna 2 (Granada / Santa Mónica)", llegada.zona, "UTF-8 intacto");
    }

    @Test
    void enviarCriticoEsTwowayYPropagaLasFallas() {
        ConsumidorCriticos caido = (lectura, actual) -> {
            throw new com.zeroc.Ice.UnknownException("consumidor sin base de datos");
        };
        ConsumidorCriticosPrx proxy = ConsumidorCriticosPrx.checkedCast(
                cliente.stringToProxy(publicar(caido, "consumidor-criticos")));

        // Reliable Messaging (13 §6): si el destino falla, el emisor se entera (no es "dispara y olvida").
        org.junit.jupiter.api.Assertions.assertThrows(com.zeroc.Ice.UnknownException.class, () -> proxy.enviarCritico(
                new LecturaValidada(datagrama(), "MT-01", "Comuna 2", "TELEMETRIA", "")));
    }
}
