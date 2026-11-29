package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.ConsumidorCriticosPrx;
import com.icesi.smartgrid.distribuido.contrato.ConsumidorLecturasPrx;
import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Los servants del consumidor por ICE real (adapter local): reparto entre replicas y criticos twoway. */
class ConsumidorIceTest {

    private static EmbeddedPostgres postgres;
    private static Communicator servidor;
    private static Communicator cliente;

    @BeforeAll
    static void arrancar() throws Exception {
        postgres = EmbeddedPostgres.builder().setServerConfig("fsync", "off")
                .setPGStartupWait(java.time.Duration.ofSeconds(60)).start();
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (!Files.isRegularFile(dir.resolve("db/init.sql"))) {
            dir = dir.getParent();
        }
        try (Connection c = postgres.getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(dir.resolve("db/init.sql")));
            s.execute("INSERT INTO circuito VALUES ('MT-01','Norte','Comuna 2')");
            s.execute("INSERT INTO transformador VALUES ('T-101','S01','MT-01',3.46,-76.51,'Comuna 2')");
        }
        servidor = Util.initialize();
        cliente = Util.initialize();
    }

    @AfterAll
    static void detener() throws Exception {
        cliente.destroy();
        servidor.destroy();
        postgres.close();
    }

    private static LecturaValidada lectura(String meter, String ts, String evento, String trafo) {
        return new LecturaValidada(new Datagrama(meter, trafo, ts, 120, 0.8, 4411.13, evento), "MT-01", "Comuna 2",
                "TELEMETRIA", "");
    }

    @Test
    void cadaMedidorLoProcesaExactamenteUnaReplica() throws Exception {
        List<String> replica0 = new CopyOnWriteArrayList<>();
        List<String> replica1 = new CopyOnWriteArrayList<>();
        ObjectAdapter adapter = servidor.createObjectAdapterWithEndpoints("Reparto", "tcp -h 127.0.0.1 -p 0");
        ConsumidorLecturasPrx a = ConsumidorLecturasPrx.uncheckedCast(adapter.addWithUUID(
                new ExtractorDatagrama(l -> replica0.add(l.datagrama.meterId), 0, 2)));
        ConsumidorLecturasPrx b = ConsumidorLecturasPrx.uncheckedCast(adapter.addWithUUID(
                new ExtractorDatagrama(l -> replica1.add(l.datagrama.meterId), 1, 2)));
        adapter.activate();

        // Como IceStorm: las DOS replicas reciben TODAS las lecturas.
        List<String> medidores = IntStream.rangeClosed(1, 200).mapToObj(i -> String.format("SM-%04d", i)).toList();
        for (String m : medidores) {
            LecturaValidada l = lectura(m, "2025-03-15T10:00:00Z", "NORMAL", "T-101");
            a.lectura(l);
            b.lectura(l);
        }

        assertEquals(200, replica0.size() + replica1.size(), "ninguna lectura se procesa dos veces ni se pierde");
        assertTrue(replica0.stream().noneMatch(replica1::contains));
        assertTrue(replica0.size() > 50 && replica1.size() > 50, "el reparto es parejo: " + replica0.size());
        adapter.destroy();
    }

    @Test
    void elIndiceDebeEstarDentroDelTotal() {
        assertThrows(IllegalArgumentException.class, () -> new ExtractorDatagrama(l -> { }, 2, 2));
        assertThrows(IllegalArgumentException.class, () -> new ExtractorDatagrama(l -> { }, 0, 0));
    }

    @Test
    void enviarCriticoTwowayGuardaLaAlarmaYUnaFallaLlegaAlEmisor() {
        EjecutorSql sql = new EjecutorSql(postgres.getPostgresDatabase());
        ObjectAdapter adapter = servidor.createObjectAdapterWithEndpoints("Criticos", "tcp -h 127.0.0.1 -p 0");
        String proxy = adapter.add(new ConsumidorCriticosIce(new ControlIdempotencia(new PersistenciaConsumidor(sql))),
                Util.stringToIdentity(ConsumidorCriticosIce.IDENTIDAD)).toString();
        adapter.activate();
        ConsumidorCriticosPrx consumidor = ConsumidorCriticosPrx.checkedCast(cliente.stringToProxy(proxy));

        LecturaValidada critico = lectura("SM-0009", "2025-03-15T10:00:30Z", "LAST_GASP", "T-101");
        consumidor.enviarCritico(critico);
        consumidor.enviarCritico(critico);   // reenvio del emisor: sin efecto

        assertEquals(1L, sql.consultar("SELECT count(*) FROM alarma WHERE meter_id = 'SM-0009'", f -> f.getLong(1)).get(0));
        // Transformador inexistente: la transaccion falla y el emisor RECIBE la falla (sigue PENDIENTE alla).
        assertThrows(com.zeroc.Ice.UnknownException.class, () -> consumidor.enviarCritico(
                lectura("SM-0010", "2025-03-15T10:00:30Z", "LAST_GASP", "T-999")));
        adapter.destroy();
    }
}
