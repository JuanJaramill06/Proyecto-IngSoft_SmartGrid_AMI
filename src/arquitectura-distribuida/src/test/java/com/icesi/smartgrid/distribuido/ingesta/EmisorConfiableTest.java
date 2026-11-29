package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Reliable Messaging, lado emisor (13 §6) contra PostgreSQL embebido con el esquema real: outbox
 * antes de enviar, confirmacion twoway, reintento de pendientes y deduplicacion del primer salto.
 */
class EmisorConfiableTest {

    private static EmbeddedPostgres servidor;

    /** Consumidor de criticos falso: recibe o "esta caido". */
    private static final class ConsumidorFalso implements EmisorConfiable.Destino {
        final List<LecturaValidada> recibidos = new CopyOnWriteArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger llamadas = new java.util.concurrent.atomic.AtomicInteger();
        volatile boolean caido;

        @Override
        public void enviarCritico(LecturaValidada lectura) {
            llamadas.incrementAndGet();
            if (caido) {
                throw new com.zeroc.Ice.ConnectionRefusedException();
            }
            recibidos.add(lectura);
        }
    }

    private EjecutorSql sql;
    private RepositorioOutbox outbox;
    private ConsumidorFalso consumidor;
    private EmisorConfiable emisor;

    @BeforeAll
    static void arrancar() throws Exception {
        servidor = EmbeddedPostgres.builder().setServerConfig("fsync", "off")
                .setPGStartupWait(java.time.Duration.ofSeconds(60)).start();
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (!Files.isRegularFile(dir.resolve("db/init.sql"))) {
            dir = dir.getParent();
        }
        try (Connection c = servidor.getPostgresDatabase().getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(dir.resolve("db/init.sql")));
        }
    }

    @AfterAll
    static void detener() throws Exception {
        servidor.close();
    }

    @BeforeEach
    void limpiar() {
        sql = new EjecutorSql(servidor.getPostgresDatabase());
        sql.actualizar("TRUNCATE outbox_critico");
        outbox = new RepositorioOutbox(sql);
        consumidor = new ConsumidorFalso();
        emisor = new EmisorConfiable(outbox, consumidor);
    }

    private static LecturaValidada critico(String meter, String ts) {
        return new LecturaValidada(new Datagrama(meter, "T-101", ts, 0, 0, 4411.2, "LAST_GASP"),
                "MT-01", "Comuna 2 (Granada / Santa Mónica)", "TELEMETRIA", "");
    }

    private String estado(String meter) {
        return sql.consultar("SELECT estado || ' ' || intentos FROM outbox_critico WHERE meter_id = ?",
                s -> s.setString(1, meter), f -> f.getString(1)).get(0);
    }

    @Test
    void conElConsumidorArribaSeGuardaSeEnviaYQuedaConfirmado() {
        emisor.entregar(critico("SM-0001", "2025-03-15T10:00:00Z"));

        assertEquals(1, consumidor.recibidos.size());
        assertEquals("CONFIRMADO 0", estado("SM-0001"));
        assertEquals(0, outbox.contarPendientes());
    }

    @Test
    void conElConsumidorCaidoNoSePierdeYSeEntregaAlVolver() {
        // AC-07-2 / AC-13-6, lado emisor: el critico queda en disco y llega cuando el consumidor vuelve.
        consumidor.caido = true;
        emisor.entregar(critico("SM-0002", "2025-03-15T10:00:00Z"));   // no lanza: el receptor responde 202
        emisor.reintentarPendientes();

        // intentos ahora cuenta las RONDAS de reintento (reclamarPendientes), no cada llamada:
        // entregar() lo intenta una vez sin reclamarlo (el primer salto, no una ronda) y falla
        // sin contarlo; la ronda de reintentarPendientes lo reclama por primera vez (1).
        assertEquals("PENDIENTE 1", estado("SM-0002"));
        assertEquals(0, consumidor.recibidos.size());

        consumidor.caido = false;
        assertEquals(1, emisor.reintentarPendientes());

        assertEquals("CONFIRMADO 2", estado("SM-0002"));
        assertEquals(List.of("SM-0002"), consumidor.recibidos.stream().map(l -> l.datagrama.meterId).toList());
        assertEquals(0, emisor.reintentarPendientes(), "ya no queda nada que reenviar");
    }

    @Test
    void elReenvioLlevaElCriticoCompletoIgualAlOriginal() {
        consumidor.caido = true;
        LecturaValidada original = new LecturaValidada(
                new Datagrama("TERM-001", "T-101", "2025-06-02T08:45:00Z", 0.5, 0.25, 12.75, "TAMPER_ALARM"),
                "MT-01", "Comuna 2 (Granada / Santa Mónica)", "CUADRILLA", "sello roto / bornera \"manipulada\"");
        emisor.entregar(original);

        consumidor.caido = false;
        emisor.reintentarPendientes();

        assertEquals(original, consumidor.recibidos.get(0), "payload JSONB ida y vuelta, tildes y comillas incluidas");
    }

    @Test
    void unConsumidorCaidoCortaLaRondaEnElPrimerFalloSinIntentarElResto() {
        // Antes: se intentaban los 500 pendientes uno por uno aunque el consumidor siguiera
        // caido, cada uno esperando el timeout de invocacion. Ahora el primer fallo de conexion
        // corta la ronda: el consumidor falso solo recibe UNA llamada, no tres.
        consumidor.caido = true;
        emisor.entregar(critico("SM-0010", "2025-03-15T10:00:00Z"));
        emisor.entregar(critico("SM-0011", "2025-03-15T10:00:01Z"));
        emisor.entregar(critico("SM-0012", "2025-03-15T10:00:02Z"));
        consumidor.llamadas.set(0);   // solo contar las llamadas de la ronda, no las de entregar()

        assertEquals(0, emisor.reintentarPendientes());

        assertEquals(1, consumidor.llamadas.get(), "la ronda debio cortar tras el primer fallo de conexion");
        assertEquals(0, consumidor.recibidos.size());
    }

    @Test
    void purgarConfirmadosBorraLoViejoYDejaLoReciente() {
        emisor.entregar(critico("SM-0020", "2025-03-15T10:00:00Z"));
        assertEquals("CONFIRMADO 0", estado("SM-0020"));

        assertEquals(0, outbox.purgarConfirmados(java.time.Instant.now().minusSeconds(3600)),
                "todavia no tiene una hora de antiguedad");
        assertEquals(1, outbox.purgarConfirmados(java.time.Instant.now().plusSeconds(1)));
        assertEquals(0L, sql.consultar("SELECT count(*) FROM outbox_critico WHERE meter_id = 'SM-0020'",
                f -> f.getLong(1)).get(0));
    }

    @Test
    void elReintentoDelDispositivoNoCreaOtraEntradaNiOtroEnvio() {
        LecturaValidada c = critico("SM-0003", "2025-03-15T10:00:00Z");

        emisor.entregar(c);
        emisor.entregar(c);   // el simulador reintento (primer salto, RF-19d)

        assertEquals(1, consumidor.recibidos.size());
        assertEquals(1L, sql.consultar("SELECT count(*) FROM outbox_critico", f -> f.getLong(1)).get(0));
    }

    @Test
    void elMismoCriticoDeOtroInstanteSiEsOtroMensaje() {
        emisor.entregar(critico("SM-0004", "2025-03-15T10:00:00Z"));
        emisor.entregar(critico("SM-0004", "2025-03-15T10:00:30Z"));

        assertEquals(2, consumidor.recibidos.size());
    }

    @Test
    void sinBaseDeDatosAvisaSaturadoParaResponder503() {
        EmisorConfiable sinBase = new EmisorConfiable(new RepositorioOutbox(new EjecutorSql(
                new com.icesi.smartgrid.distribuido.comun.FuenteDatos("jdbc:postgresql://127.0.0.1:1/x", "x", "x"))),
                consumidor);

        assertThrows(Entrega.Saturado.class, () -> sinBase.entregar(critico("SM-0005", "2025-03-15T10:00:00Z")));
        assertEquals(0, consumidor.recibidos.size(), "sin outbox no se envia: no habria como garantizarlo");
    }

    @Test
    void laEntregaDelReceptorSeparaNormalesDeCriticos() {
        List<String> aIceStorm = new CopyOnWriteArrayList<>();
        Entrega politica = new Entrega() {
            private final EntregaReceptor real = new EntregaReceptor(null, emisor);

            @Override
            public void publicarLectura(LecturaValidada l) {
                aIceStorm.add(l.datagrama.meterId);   // At-Most-Once, sin outbox
            }

            @Override
            public void entregarCritico(LecturaValidada l) {
                real.entregarCritico(l);              // Exactly-Once en efecto, con outbox
            }
        };

        politica.publicarLectura(critico("SM-0006", "2025-03-15T10:00:00Z"));
        politica.entregarCritico(critico("SM-0007", "2025-03-15T10:00:00Z"));

        assertEquals(List.of("SM-0006"), aIceStorm);
        assertEquals(1L, sql.consultar("SELECT count(*) FROM outbox_critico", f -> f.getLong(1)).get(0));
    }
}
