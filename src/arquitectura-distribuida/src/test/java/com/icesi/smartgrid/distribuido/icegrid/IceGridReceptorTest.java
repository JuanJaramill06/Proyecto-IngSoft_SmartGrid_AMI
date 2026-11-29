package com.icesi.smartgrid.distribuido.icegrid;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.distribuido.contrato.ServicioIngestaPrx;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.TCPConnectionInfo;
import com.zeroc.Ice.Util;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Broker (13 §4, D-21/D-26) de punta a punta con IceGrid REAL: un nodo con registro colocado
 * carga despliegue/distribuido/icegrid/smartgrid.xml (IceStorm + 2 receptores en un
 * replica-group) y un cliente llama a "receptor-datagramas" SOLO por identidad. Comprueba que
 * IceGrid reparte entre las dos replicas y que el receptor completo responde (202, 401, 400,
 * critico guardado en el outbox aunque el consumidor no este desplegado).
 *
 * <p>Necesita ZeroC Ice 3.7 instalado (icegridnode, icegridadmin, icebox); si no esta, se omite.</p>
 */
class IceGridReceptorTest {

    @TempDir
    static Path dir;

    private static EmbeddedPostgres postgres;
    private static Process nodo;
    private static Path binIce;
    private static Path configNodo;
    private static Communicator cliente;

    @BeforeAll
    static void levantarIceGrid() throws Exception {
        Optional<Path> bin = buscarBinIce();
        assumeTrue(bin.isPresent(), "no hay ZeroC Ice 3.7 (icegridnode) en esta maquina");
        binIce = bin.get();
        Path raiz = raizDelRepositorio();

        postgres = EmbeddedPostgres.builder().setServerConfig("fsync", "off")
                .setPGStartupWait(java.time.Duration.ofSeconds(60)).start();
        try (Connection c = postgres.getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(raiz.resolve("db/init.sql")));
            s.execute("INSERT INTO circuito VALUES ('MT-01','Norte','Comuna 2')");
            s.execute("INSERT INTO transformador VALUES ('T-101','S01','MT-01',3.46,-76.51,'Comuna 2')");
            s.execute("INSERT INTO medidor VALUES ('MACRO-T-101','T-101',TRUE), ('SM-0001','T-101',FALSE)");
            // Medidores de las pruebas de AC: SM-1xxx (rafaga de lecturas) y SM-2xxx (criticos).
            s.execute("INSERT INTO medidor SELECT 'SM-' || i, 'T-101', FALSE FROM generate_series(1000, 1099) i");
            s.execute("INSERT INTO medidor SELECT 'SM-' || i, 'T-101', FALSE FROM generate_series(2000, 2029) i");
        }

        int puertoRegistro = puertoLibre();
        String locator = "SmartGridIceGrid/Locator:tcp -h 127.0.0.1 -p " + puertoRegistro;
        configNodo = dir.resolve("nodo.cfg");
        Files.writeString(configNodo, String.join("\n",
                "IceGrid.InstanceName=SmartGridIceGrid",
                "Ice.Default.Locator=" + locator,
                "IceGrid.Node.CollocateRegistry=1",
                "IceGrid.Node.Name=nodo1",
                "IceGrid.Node.Output=" + Files.createDirectories(dir.resolve("salidas")),
                "IceGrid.Node.Trace.Activator=1", "IceGrid.Node.Trace.Adapter=1",
                "IceGrid.Node.Endpoints=tcp -h 127.0.0.1",
                "IceGrid.Node.Data=" + Files.createDirectories(dir.resolve("nodo")),
                "IceGrid.Registry.Client.Endpoints=tcp -h 127.0.0.1 -p " + puertoRegistro,
                "IceGrid.Registry.Server.Endpoints=tcp -h 127.0.0.1",
                "IceGrid.Registry.Internal.Endpoints=tcp -h 127.0.0.1",
                "IceGrid.Registry.LMDB.Path=" + Files.createDirectories(dir.resolve("registro")),
                "IceGrid.Registry.AdminPermissionsVerifier=SmartGridIceGrid/NullPermissionsVerifier",
                "IceGridAdmin.Username=prueba", "IceGridAdmin.Password=prueba", ""));

        ProcessBuilder pb = new ProcessBuilder(binIce.resolve(ejecutable("icegridnode")).toString(),
                "--Ice.Config=" + configNodo)
                .directory(dir.toFile()).redirectErrorStream(true).redirectOutput(dir.resolve("nodo.log").toFile());
        Map<String, String> env = pb.environment();
        // Los servidores heredan el entorno del nodo: base y claves NO van en el descriptor (RNF-02).
        env.put("PATH", binIce + java.io.File.pathSeparator + env.getOrDefault("PATH", ""));
        env.put("SMARTGRID_DB_HOST", "127.0.0.1");
        env.put("SMARTGRID_DB_PORT", String.valueOf(postgres.getPort()));
        env.put("SMARTGRID_DB_NAME", "postgres");
        env.put("SMARTGRID_DB_USER", "postgres");
        env.put("SMARTGRID_DB_PASSWORD", "postgres");
        env.put("SMARTGRID_CLAVE_MEDIDORES", "clave-sm");
        nodo = pb.start();

        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties();
        datos.properties.setProperty("Ice.Default.Locator", locator);
        cliente = Util.initialize(datos);
        esperar(() -> {
            cliente.getDefaultLocator().ice_ping();
            return true;
        }, 20, "el registro de IceGrid no arranco");

        // Cargar la aplicacion (lo mismo que hara el script de despliegue).
        String classpath = System.getProperty("java.class.path");
        Path comandos = dir.resolve("comandos.txt");
        Files.writeString(comandos, "application add \"" + raiz.resolve("despliegue/distribuido/icegrid/smartgrid.xml")
                + "\" java=\"" + Path.of(System.getProperty("java.home"), "bin", ejecutable("java"))
                + "\" classpath=\"" + classpath.replace("\\", "/")
                + "\" storm.dir=\"" + Files.createDirectories(dir.resolve("storm")).toString().replace("\\", "/") + "\"\n");
        admin(comandos);
    }

    @AfterAll
    static void apagar() throws Exception {
        if (nodo != null) {
            try {
                Path parar = dir.resolve("parar.txt");
                Files.writeString(parar, "node shutdown nodo1\n");
                admin(parar);
            } catch (Exception | AssertionError ignorada) {
                // si el nodo ya no responde, se fuerza abajo
            }
            nodo.waitFor(20, TimeUnit.SECONDS);
            nodo.descendants().forEach(ProcessHandle::destroyForcibly);
            nodo.destroyForcibly();
        }
        if (cliente != null) {
            cliente.destroy();
        }
        if (postgres != null) {
            postgres.close();
        }
    }

    private static ServicioIngestaPrx receptorSinCacheDeConexion() {
        // Sin cache: cada llamada vuelve a preguntar al Broker -> se ve el round-robin.
        return ServicioIngestaPrx.uncheckedCast(cliente.stringToProxy("receptor-datagramas")
                .ice_connectionCached(false).ice_locatorCacheTimeout(0));
    }

    private static Datagrama datagrama(String meter, String evento, Instant ts) {
        return new Datagrama(meter, "T-101", ts.toString(), 120, 0.8, 4411.13, evento);
    }

    @Test
    void elBrokerLocalizaAlReceptorPorIdentidadYRepartaEntreLasDosReplicas() throws Exception {
        ServicioIngestaPrx receptor = receptorSinCacheDeConexion();
        Set<Integer> puertos = new HashSet<>();
        Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(60);
        int[] enviados = {0};
        String[] ultima = {"(ninguna)"};
        // Las dos replicas arrancan a la vez pero cada una carga la red desde la base: se espera
        // hasta ver respuestas 202 de DOS adapters distintos (cada llamada pregunta al Broker).
        try {
            esperar(() -> {
                // UNA consulta al Broker por vuelta: se obtiene la conexion y se envia por ella
                // (dos consultas por vuelta caerian siempre en la misma replica del round-robin).
                com.zeroc.Ice.Connection conexion = receptor.ice_getConnection();
                Respuesta r = receptor.ice_fixed(conexion).enviarDatagrama("clave-sm",
                        datagrama("SM-0001", "NORMAL", base.plusMillis(enviados[0]++)));
                ultima[0] = r.codigo + " " + String.join(" | ", r.motivos);
                if (r.codigo == 202) {
                    puertos.add(((TCPConnectionInfo) conexion.getInfo()).remotePort);
                }
                return puertos.size() == 2;
            }, 90, "IceGrid debio repartir entre receptor-1 y receptor-2");
        } catch (AssertionError e) {
            throw new AssertionError("puertos " + puertos + ", " + enviados[0] + " envios, ultima respuesta: "
                    + ultima[0] + "\n" + e.getMessage(), e);
        }

        assertEquals(2, puertos.size());
    }

    @Test
    void elReceptorDesplegadoProtegeValidaYGuardaLosCriticos() throws Exception {
        ServicioIngestaPrx receptor = receptorSinCacheDeConexion();
        esperar(() -> receptor.enviarDatagrama("clave-sm", datagrama("SM-0001", "NORMAL", Instant.now())).codigo == 202,
                90, "el receptor no quedo listo");
        Instant ts = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(120);

        assertEquals(401, receptor.enviarDatagrama("otra", datagrama("SM-0001", "NORMAL", ts)).codigo);
        assertEquals(400, receptor.enviarDatagrama("clave-sm",
                new Datagrama("SM-0001", "T-999", ts.toString(), 500, 0.8, 1, "NORMAL")).codigo);
        Respuesta critico = receptor.enviarDatagrama("clave-sm", datagrama("SM-0001", "LAST_GASP", ts));

        // Receptor -> outbox -> enviarCritico (consumidor localizado por IceGrid) -> inbox -> alarma.
        assertEquals(202, critico.codigo);
        assertTrue(critico.critico);
        esperar(() -> "CONFIRMADO".equals(texto("SELECT estado FROM outbox_critico WHERE event_code = 'LAST_GASP'"))
                && "1".equals(texto("SELECT count(*) FROM alarma WHERE event_code = 'LAST_GASP'")),
                60, "el critico debio llegar al consumidor y quedar como alarma");
    }

    /** AC-07-1: bajo rafaga, TODO lo que el receptor acepto (202) termina persistido en lectura. */
    @Test
    void ac07_1_todoLoAceptadoBajoRafagaQuedaPersistido() throws Exception {
        ServicioIngestaPrx receptor = receptorSinCacheDeConexion();
        // Listo = el receptor acepta Y un consumidor ya persistio (suscripcion hecha; At-Most-Once
        // descarta lo publicado sin suscriptor).
        esperar(() -> receptor.enviarDatagrama("clave-sm", datagrama("SM-0001", "NORMAL", Instant.now())).codigo == 202
                && Integer.parseInt(texto("SELECT count(*) FROM lectura WHERE meter_id = 'SM-0001'")) > 0,
                90, "receptor y consumidores no quedaron listos");
        Thread.sleep(3000);   // las dos replicas del consumidor suscritas

        Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(600);
        List<CompletableFuture<Respuesta>> envios = new ArrayList<>();
        for (int k = 0; k < 10; k++) {
            for (int m = 1000; m < 1100; m++) {
                envios.add(receptor.enviarDatagramaAsync("clave-sm", datagrama("SM-" + m, "NORMAL", base.plusSeconds(k))));
            }
        }
        long aceptadas = 0;
        for (CompletableFuture<Respuesta> e : envios) {
            int codigo = e.get(30, TimeUnit.SECONDS).codigo;
            assertTrue(codigo == 202 || codigo == 503, "respuesta inesperada " + codigo);
            aceptadas += codigo == 202 ? 1 : 0;
        }
        long total = aceptadas;
        assertTrue(total > 0, "ninguna lectura fue aceptada");
        String cuenta = "SELECT count(*) FROM lectura WHERE meter_id BETWEEN 'SM-1000' AND 'SM-1099'";
        try {
            esperar(() -> Long.parseLong(texto(cuenta)) == total, 60, total + " aceptadas debian quedar persistidas");
        } catch (AssertionError e) {
            throw new AssertionError("persistidas " + texto(cuenta) + " de " + total + "; medidores con lectura "
                    + texto("SELECT count(DISTINCT meter_id) FROM lectura WHERE meter_id BETWEEN 'SM-1000' AND 'SM-1099'")
                    + "\n" + e.getMessage(), e);
        }
        Thread.sleep(2000);   // y ninguna se escribe dos veces
        assertEquals(total, Long.parseLong(texto(cuenta)));
    }

    /** AC-07-2 / AC-13-6: con un consumidor caido 10 s, ningun critico se pierde ni se duplica. */
    @Test
    void ac07_2_conUnConsumidorCaidoNingunCriticoSePierdeNiSeDuplica() throws Exception {
        ServicioIngestaPrx receptor = receptorSinCacheDeConexion();
        esperar(() -> receptor.enviarDatagrama("clave-sm", datagrama("SM-0001", "NORMAL", Instant.now())).codigo == 202,
                90, "el receptor no quedo listo");
        Path parar = dir.resolve("parar-consumidor.txt");
        Files.writeString(parar, "server disable consumidor-0\nserver stop consumidor-0\n");
        admin(parar);

        Instant ts = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(300);
        long inicio = System.currentTimeMillis();
        for (int m = 2000; m < 2030; m++) {
            Respuesta r = receptor.enviarDatagrama("clave-sm", datagrama("SM-" + m, "TAMPER_ALARM", ts));
            assertEquals(202, r.codigo);
            assertTrue(r.critico);
        }
        Thread.sleep(Math.max(0, 10_000 - (System.currentTimeMillis() - inicio)));   // caido ~10 s
        Path volver = dir.resolve("volver-consumidor.txt");
        Files.writeString(volver, "server enable consumidor-0\nserver start consumidor-0\n");
        admin(volver);

        esperar(() -> "30".equals(texto("SELECT count(*) FROM outbox_critico WHERE event_code = 'TAMPER_ALARM'"
                        + " AND estado = 'CONFIRMADO'")), 90, "los 30 criticos debian quedar CONFIRMADOS");
        assertEquals("30", texto("SELECT count(*) FROM alarma WHERE event_code = 'TAMPER_ALARM'"), "ninguno perdido");
        assertEquals("30", texto("SELECT count(DISTINCT meter_id) FROM alarma WHERE event_code = 'TAMPER_ALARM'"),
                "ninguno duplicado");
    }

    // ------------------------------------------------------------------ utilidades

    private static void admin(Path comandos) throws Exception {
        Process p = new ProcessBuilder(binIce.resolve(ejecutable("icegridadmin")).toString(),
                "--Ice.Config=" + configNodo)
                .redirectErrorStream(true).redirectInput(comandos.toFile()).start();
        String salida = new String(p.getInputStream().readAllBytes());
        assertTrue(p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0, "icegridadmin fallo: " + salida);
    }

    @FunctionalInterface
    private interface Condicion {
        boolean cumple() throws Exception;
    }

    private static void esperar(Condicion condicion, int segundos, String error) throws Exception {
        long limite = System.currentTimeMillis() + segundos * 1000L;
        Exception ultima = null;
        while (System.currentTimeMillis() < limite) {
            try {
                if (condicion.cumple()) {
                    return;
                }
            } catch (Exception e) {
                ultima = e;
            }
            Thread.sleep(500);
        }
        throw new AssertionError(error + (ultima == null ? "" : ": " + ultima) + "\n--- nodo.log ---\n"
                + finalDelLog(), ultima);
    }

    private static String finalDelLog() {
        try {
            StringBuilder todo = new StringBuilder(Files.readString(dir.resolve("nodo.log")));
            try (Stream<Path> salidas = Files.list(dir.resolve("salidas"))) {
                for (Path s : salidas.toList()) {
                    todo.append("\n--- ").append(s.getFileName()).append(" ---\n").append(Files.readString(s));
                }
            }
            return todo.substring(Math.max(0, todo.length() - 6000));
        } catch (IOException e) {
            return "(sin log)";
        }
    }

    private static String texto(String consulta) throws Exception {
        try (Connection c = postgres.getPostgresDatabase().getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery(consulta)) {
            return r.next() ? r.getString(1) : null;
        }
    }

    private static String ejecutable(String nombre) {
        return System.getProperty("os.name").toLowerCase().contains("win") ? nombre + ".exe" : nombre;
    }

    private static Optional<Path> buscarBinIce() throws IOException {
        for (String carpeta : System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            if (!carpeta.isBlank() && Files.isExecutable(Path.of(carpeta, ejecutable("icegridnode")))) {
                return Optional.of(Path.of(carpeta));
            }
        }
        Path zeroc = Path.of("C:/Program Files/ZeroC");
        if (Files.isDirectory(zeroc)) {
            try (Stream<Path> versiones = Files.list(zeroc)) {
                return versiones.filter(v -> v.getFileName().toString().startsWith("Ice-3.7"))
                        .map(v -> v.resolve("bin")).filter(b -> Files.isExecutable(b.resolve("icegridnode.exe")))
                        .findFirst();
            }
        }
        return Optional.empty();
    }

    private static Path raizDelRepositorio() {
        Path d = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (!Files.isRegularFile(d.resolve("db/init.sql"))) {
            d = d.getParent();
        }
        return d;
    }

    private static int puertoLibre() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

}
