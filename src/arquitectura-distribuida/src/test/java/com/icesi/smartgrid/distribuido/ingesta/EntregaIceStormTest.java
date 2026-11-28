package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturas;
import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturasPrx;
import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import com.zeroc.IceStorm.TopicManagerPrx;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Asynchronous Queuing (13 §5) contra un IceStorm REAL: levanta {@code icebox} con el servicio
 * IceStorm (ZeroC Ice 3.7) en puertos libres, publica con {@link EntregaIceStorm} y comprueba que
 * un suscriptor (como sera el consumidor-datagramas) recibe. Si la maquina no tiene icebox, la
 * prueba se omite (en el laboratorio IceStorm corre en su contenedor).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EntregaIceStormTest {

    @TempDir
    static Path dir;

    private static Process icebox;
    private static Communicator ice;
    private static TopicManagerPrx topicos;

    @BeforeAll
    static void levantarIceStorm() throws Exception {
        Optional<Path> ejecutable = buscarIcebox();
        assumeTrue(ejecutable.isPresent(), "no hay icebox de ZeroC Ice 3.7 en esta maquina");
        int puertoTopicos = puertoLibre();
        int puertoPublicacion = puertoLibre();
        Path db = Files.createDirectories(dir.resolve("db"));
        Path config = dir.resolve("icebox.cfg");
        Files.writeString(config, String.join("\n",
                "IceBox.Service.IceStorm=IceStormService,37:createIceStorm --Ice.Config=" + config,
                "IceStorm.InstanceName=SmartGridStorm",
                "IceStorm.TopicManager.Endpoints=tcp -h 127.0.0.1 -p " + puertoTopicos,
                "IceStorm.Publish.Endpoints=tcp -h 127.0.0.1 -p " + puertoPublicacion,
                "IceStorm.LMDB.Path=" + db,
                "IceStorm.LMDB.MapSize=10", ""));
        icebox = new ProcessBuilder(ejecutable.get().toString(), "--Ice.Config=" + config)
                .directory(ejecutable.get().getParent().toFile())
                .redirectErrorStream(true).redirectOutput(dir.resolve("icebox.log").toFile()).start();

        ice = Util.initialize();
        String proxy = "SmartGridStorm/TopicManager:tcp -h 127.0.0.1 -p " + puertoTopicos;
        long limite = System.currentTimeMillis() + 15_000;
        while (topicos == null) {
            try {
                topicos = TopicManagerPrx.checkedCast(ice.stringToProxy(proxy));
            } catch (com.zeroc.Ice.ConnectFailedException todaviaNo) {
                if (System.currentTimeMillis() > limite) {
                    throw new IllegalStateException("IceStorm no arranco: " + Files.readString(dir.resolve("icebox.log")));
                }
                Thread.sleep(200);
            }
        }
    }

    @AfterAll
    static void apagar() {
        if (ice != null) {
            ice.destroy();
        }
        if (icebox != null) {
            icebox.destroyForcibly();
        }
    }

    private static Optional<Path> buscarIcebox() throws IOException {
        for (String carpeta : System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            for (String nombre : new String[]{"icebox", "icebox.exe"}) {
                Path p = Path.of(carpeta, nombre);
                if (Files.isExecutable(p)) {
                    return Optional.of(p);
                }
            }
        }
        Path zeroc = Path.of("C:/Program Files/ZeroC");
        if (Files.isDirectory(zeroc)) {
            try (Stream<Path> versiones = Files.list(zeroc)) {
                return versiones.filter(v -> v.getFileName().toString().startsWith("Ice-3.7"))
                        .map(v -> v.resolve("bin/icebox.exe")).filter(Files::isExecutable).findFirst();
            }
        }
        return Optional.empty();
    }

    private static int puertoLibre() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    /** Suscribe un consumidor de prueba al topico y devuelve lo que le llegue. */
    private static BlockingQueue<LecturaValidada> suscribir(String topico) throws Exception {
        BlockingQueue<LecturaValidada> recibidas = new LinkedBlockingQueue<>();
        ObjectAdapter adapter = ice.createObjectAdapterWithEndpoints("Suscriptor-" + topico, "tcp -h 127.0.0.1 -p 0");
        ConsumidorLecturas consumidor = (lectura, actual) -> recibidas.add(lectura);
        ConsumidorLecturasPrx proxy = ConsumidorLecturasPrx.uncheckedCast(
                adapter.addWithUUID(consumidor));   // "ordered" exige suscriptor twoway
        adapter.activate();
        Map<String, String> qos = new HashMap<>();
        qos.put("reliability", "ordered");
        EntregaIceStorm.topico(topicos, topico).subscribeAndGetPublisher(qos, proxy);
        return recibidas;
    }

    private static LecturaValidada lectura(String meter, String evento) {
        return new LecturaValidada(new Datagrama(meter, "T-101", "2025-03-15T09:59:30Z", 120, 0.8, 4411.13, evento),
                "MT-01", "Comuna 2", "TELEMETRIA", "");
    }

    @Test
    void lasLecturasSePublicanEnElTopicoYLlegaAlSuscriptor() throws Exception {
        BlockingQueue<LecturaValidada> recibidas = suscribir(EntregaIceStorm.TOPICO_LECTURAS);
        EntregaIceStorm entrega = new EntregaIceStorm(topicos);

        for (int i = 1; i <= 100; i++) {
            entrega.publicarLectura(lectura(String.format("SM-%04d", i), "NORMAL"));
        }

        // reliability=ordered: llegan todas y en el orden publicado.
        for (int i = 1; i <= 100; i++) {
            LecturaValidada llegada = recibidas.poll(10, TimeUnit.SECONDS);
            assertNotNull(llegada, "falto la lectura " + i);
            assertEquals(String.format("SM-%04d", i), llegada.datagrama.meterId);
        }
    }

    @Test
    void losCriticosVanASuPropioTopico() throws Exception {
        BlockingQueue<LecturaValidada> criticos = suscribir(EntregaIceStorm.TOPICO_CRITICOS);
        EntregaIceStorm entrega = new EntregaIceStorm(topicos);

        entrega.entregarCritico(lectura("SM-0001", "LAST_GASP"));

        assertEquals("LAST_GASP", criticos.poll(10, TimeUnit.SECONDS).datagrama.eventCode);
    }

    @Test
    @Order(Integer.MAX_VALUE)   // apaga IceStorm: va de ultima
    void sinIceStormLaEntregaAvisaSaturadoParaResponder503() throws Exception {
        try (Communicator otro = Util.initialize()) {
            // Un TopicManager que nadie atiende (puerto cerrado).
            TopicManagerPrx inexistente = TopicManagerPrx.uncheckedCast(
                    otro.stringToProxy("SmartGridStorm/TopicManager:tcp -h 127.0.0.1 -p " + puertoLibre()));
            assertThrows(com.zeroc.Ice.ConnectFailedException.class, () -> new EntregaIceStorm(inexistente));
        }
        // IceStorm se cae despues de arrancar: publicar avisa Saturado.
        EntregaIceStorm entrega = new EntregaIceStorm(topicos);
        icebox.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        assertThrows(Entrega.Saturado.class, () -> {
            for (int i = 0; i < 50; i++) {   // oneway: la falla aparece al reconectar
                entrega.publicarLectura(lectura("SM-0001", "NORMAL"));
                Thread.sleep(50);
            }
        });
        assertThrows(Entrega.Saturado.class, () -> entrega.entregarCritico(lectura("SM-0001", "LAST_GASP")));
    }
}
