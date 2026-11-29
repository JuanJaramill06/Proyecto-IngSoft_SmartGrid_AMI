package com.icesi.smartgrid.distribuido.icegrid;

import com.icesi.smartgrid.distribuido.contrato.EstadoEjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.ServicioAnaliticaPrx;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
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
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Broker (13 §4/§9, D-20/D-21, AC-07-5/AC-13-9) de punta a punta con IceGrid REAL: carga el
 * MISMO despliegue/distribuido/icegrid/smartgrid.xml que {@link IceGridReceptorTest}, que
 * registra {@code maestro-analitica} y 3 {@code worker-balance} como procesos SEPARADOS. Un
 * cliente dispara el balance invocando SOLO la identidad "maestro-analitica" (nunca IP/puerto);
 * los 3 workers, procesos aparte, lo localizan igual y se reparten las tareas.
 *
 * <p>La transparencia de localizacion (AC-07-5: reubicar el maestro a otro puerto sin tocar a los
 * workers) usa el MISMO mecanismo de IceGrid (proxy indirecto por identidad) que
 * {@link IceGridReceptorTest#elBrokerLocalizaAlReceptorPorIdentidadYRepartaEntreLasDosReplicas}
 * ya verifica ahi: no se repite aqui para no duplicar infraestructura de prueba.</p>
 *
 * <p>Necesita ZeroC Ice 3.7 instalado (icegridnode, icegridadmin, icebox); si no esta, se omite.</p>
 */
class IceGridMaestroTest {

    @TempDir
    static Path dir;

    private static EmbeddedPostgres postgres;
    private static Process nodo;
    private static Path binIce;
    private static Path configNodo;
    private static Communicator cliente;

    @BeforeAll
    static void levantarIceGrid() throws Exception {
        var bin = buscarBinIce();
        assumeTrue(bin.isPresent(), "no hay ZeroC Ice 3.7 (icegridnode) en esta maquina");
        binIce = bin.get();
        Path raiz = raizDelRepositorio();

        postgres = EmbeddedPostgres.builder().setServerConfig("fsync", "off")
                .setPGStartupWait(java.time.Duration.ofSeconds(60)).start();
        try (Connection c = postgres.getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(raiz.resolve("db/init.sql")));
            s.execute("INSERT INTO circuito VALUES ('C-1','Circuito 1','norte')");
            s.execute("INSERT INTO transformador VALUES "
                    + "('T-101','T101','C-1',3.3,-76.5,'norte'), ('T-102','T102','C-1',3.3,-76.5,'norte')");
            s.execute("INSERT INTO medidor VALUES "
                    + "('MACRO-T-101','T-101',TRUE), ('SM-0001','T-101',FALSE), "
                    + "('MACRO-T-102','T-102',TRUE), ('SM-0002','T-102',FALSE)");
            s.execute("INSERT INTO lectura (meter_id, transformer_id, ts, voltage_rms, active_power, "
                    + "cumulative_kwh, event_code) VALUES "
                    + "('MACRO-T-101','T-101','2025-01-01T00:00:00Z',120,0.8,0,'NORMAL'), "
                    + "('MACRO-T-101','T-101','2025-01-31T23:59:30Z',120,0.8,10000,'NORMAL'), "
                    + "('SM-0001','T-101','2025-01-01T00:00:00Z',120,0.8,0,'NORMAL'), "
                    + "('SM-0001','T-101','2025-01-31T23:59:30Z',120,0.8,9700,'NORMAL'), "
                    + "('MACRO-T-102','T-102','2025-01-01T00:00:00Z',120,0.8,0,'NORMAL'), "
                    + "('MACRO-T-102','T-102','2025-01-31T23:59:30Z',120,0.8,10000,'NORMAL'), "
                    + "('SM-0002','T-102','2025-01-01T00:00:00Z',120,0.8,0,'NORMAL'), "
                    + "('SM-0002','T-102','2025-01-31T23:59:30Z',120,0.8,9700,'NORMAL')");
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

    /**
     * AC-07-5/AC-13-9: el cliente solo conoce la identidad "maestro-analitica" (Broker); los 3
     * worker-balance son procesos aparte, ya corriendo, que la localizan igual. El resultado
     * debe quedar COMPLETADA con los 2 transformadores calculados por los workers externos.
     */
    @Test
    void losTresWorkersExternosLocalizanAlMaestroPorIdentidadYCompletanElBalance() throws Exception {
        ServicioAnaliticaPrx maestro = ServicioAnaliticaPrx.checkedCast(
                esperarProxy("maestro-analitica", 60));

        maestro.ejecutarAnio(2025, new int[] {1}, new String[0]);

        esperar(() -> maestro.obtenerUltimaEjecucion().estado != EstadoEjecucionBalance.EnCurso,
                60, "el balance no termino a tiempo");

        var fin = maestro.obtenerUltimaEjecucion();
        assertEquals(EstadoEjecucionBalance.Completada, fin.estado, "error: " + fin.error);
        assertEquals(2, fin.transformadoresCalculados);
        assertEquals(1, fin.circuitosCalculados);
    }

    private static com.zeroc.Ice.ObjectPrx esperarProxy(String identidad, int segundos) throws Exception {
        com.zeroc.Ice.ObjectPrx[] resultado = new com.zeroc.Ice.ObjectPrx[1];
        esperar(() -> {
            com.zeroc.Ice.ObjectPrx prx = cliente.stringToProxy(identidad);
            prx.ice_ping();
            resultado[0] = prx;
            return true;
        }, segundos, "no se pudo contactar a " + identidad);
        return resultado[0];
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
        throw new AssertionError(error + (ultima == null ? "" : ": " + ultima) + "\n--- nodo.log ---\n" + finalDelLog(), ultima);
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

    private static void admin(Path comandos) throws Exception {
        Process p = new ProcessBuilder(binIce.resolve(ejecutable("icegridadmin")).toString(),
                "--Ice.Config=" + configNodo)
                .redirectErrorStream(true).redirectInput(comandos.toFile()).start();
        String salida = new String(p.getInputStream().readAllBytes());
        if (!(p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0)) {
            throw new AssertionError("icegridadmin fallo: " + salida);
        }
    }

    private static String ejecutable(String nombre) {
        return System.getProperty("os.name").toLowerCase().contains("win") ? nombre + ".exe" : nombre;
    }

    private static java.util.Optional<Path> buscarBinIce() throws IOException {
        for (String carpeta : System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            if (!carpeta.isBlank() && Files.isExecutable(Path.of(carpeta, ejecutable("icegridnode")))) {
                return java.util.Optional.of(Path.of(carpeta));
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
        return java.util.Optional.empty();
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
