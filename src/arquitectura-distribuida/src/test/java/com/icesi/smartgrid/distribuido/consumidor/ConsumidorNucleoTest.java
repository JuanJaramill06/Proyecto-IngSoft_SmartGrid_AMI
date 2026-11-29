package com.icesi.smartgrid.distribuido.consumidor;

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
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Consumidor sin red (13 §6 lado destino, §8 Producer-Consumer) contra PostgreSQL embebido con el
 * esquema real: escritura por lotes, estado, inbox sin duplicados y dead-letter.
 */
class ConsumidorNucleoTest {

    private static EmbeddedPostgres servidor;
    private EjecutorSql sql;
    private PersistenciaConsumidor persistencia;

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
            s.execute("INSERT INTO circuito VALUES ('MT-01','Norte','Comuna 2')");
            s.execute("INSERT INTO transformador VALUES ('T-101','S01','MT-01',3.46,-76.51,'Comuna 2')");
        }
    }

    @AfterAll
    static void detener() throws Exception {
        servidor.close();
    }

    @BeforeEach
    void limpiar() {
        sql = new EjecutorSql(servidor.getPostgresDatabase());
        sql.actualizar("TRUNCATE lectura, evento, estado_red, alarma, inbox_critico");
        persistencia = new PersistenciaConsumidor(sql);
    }

    private long contar(String consulta) {
        return sql.consultar(consulta, f -> f.getLong(1)).get(0);
    }

    private static LecturaValidada lectura(String meter, String trafo, Instant ts, String evento) {
        return new LecturaValidada(new Datagrama(meter, trafo, ts.toString(), 120, 0.8, 4411.13, evento),
                "MT-01", "Comuna 2", "TELEMETRIA", "");
    }

    private static void esperar(BooleanSupplier condicion) throws InterruptedException {
        long limite = System.currentTimeMillis() + 60_000;
        while (!condicion.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < limite, "no ocurrio a tiempo");
            Thread.sleep(50);
        }
    }

    // ------------------------------------------------------------------ Producer-Consumer

    @Test
    void lasLecturasProducidasSeGuardanPorLotesConSuEstado() throws Exception {
        Instant t0 = Instant.parse("2025-03-15T10:00:00Z");
        try (BuferLecturas bufer = new BuferLecturas(persistencia, (l, m) -> { }, 1000, 2)) {
            for (int i = 0; i < 1200; i++) {
                bufer.producir(lectura(String.format("SM-%04d", i % 60 + 1), "T-101", t0.plusSeconds(30L * (i / 60)),
                        "NORMAL"));
            }
            esperar(() -> bufer.guardadas() == 1200);
        }

        assertEquals(1200, contar("SELECT count(*) FROM lectura"));
        assertEquals(60, contar("SELECT count(*) FROM estado_red WHERE entidad_tipo = 'MEDIDOR' AND estado = 'NORMAL'"));
        assertEquals(0, contar("SELECT count(*) FROM evento"));
    }

    @Test
    void unEventoNoCriticoDejaEventoYAlertaYUnaLecturaRepetidaNoDuplica() throws Exception {
        Instant t = Instant.parse("2025-04-01T08:00:00Z");
        try (BuferLecturas bufer = new BuferLecturas(persistencia, (l, m) -> { }, 100, 1)) {
            bufer.producir(lectura("SM-0001", "T-101", t, "VOLTAGE_SAG"));
            bufer.producir(lectura("SM-0002", "T-101", t, "NORMAL"));
            bufer.producir(lectura("SM-0002", "T-101", t, "NORMAL"));   // repetida
            esperar(() -> bufer.guardadas() == 3);
        }

        assertEquals(2, contar("SELECT count(*) FROM lectura"), "RF-27: idempotente por (meter_id, timestamp)");
        assertEquals(1, contar("SELECT count(*) FROM evento WHERE event_code = 'VOLTAGE_SAG'"));
        assertEquals(3, contar("SELECT count(*) FROM estado_red WHERE estado = 'ALERTA'"),
                "medidor, transformador y circuito en ALERTA");
    }

    @Test
    void unaLecturaMalaVaALaDeadLetterSinFrenarAlResto() throws Exception {
        List<String> dlq = new CopyOnWriteArrayList<>();
        Instant t = Instant.parse("2025-05-01T00:00:00Z");
        try (BuferLecturas bufer = new BuferLecturas(persistencia, (l, motivo) -> dlq.add(l.datagrama.meterId), 100, 1)) {
            // T-999 no existe: el evento viola la llave foranea y hace fallar su lote.
            bufer.producir(lectura("SM-0001", "T-101", t, "NORMAL"));
            bufer.producir(lectura("SM-0099", "T-999", t, "VOLTAGE_SAG"));
            bufer.producir(lectura("SM-0002", "T-101", t, "NORMAL"));
            esperar(() -> bufer.guardadas() + bufer.enviadasADeadLetter() == 3);
        }

        assertEquals(List.of("SM-0099"), dlq, "AC-13-5: el mensaje corrupto termina en la DLQ");
        assertEquals(2, contar("SELECT count(*) FROM lectura WHERE meter_id IN ('SM-0001','SM-0002')"));
    }

    @Test
    void laDeadLetterRealQuedaEnLaTablaNoEnUnTopicoSinSuscriptor() throws Exception {
        // RF-30b: antes se publicaba en topic.lecturas.dlq (IceStorm descarta lo publicado en
        // un tema sin suscriptor); ahora queda en lectura_descartada, sin depender de nadie.
        var repositorio = new com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturaDescartada(sql);
        DeadLetterPostgres deadLetter = new DeadLetterPostgres(repositorio);
        Instant t = Instant.parse("2025-05-02T00:00:00Z");
        try (BuferLecturas bufer = new BuferLecturas(persistencia, deadLetter, 100, 1)) {
            bufer.producir(lectura("SM-0099", "T-999", t, "VOLTAGE_SAG"));   // T-999 no existe
            esperar(() -> bufer.enviadasADeadLetter() == 1);
        }

        assertEquals(1, repositorio.contar());
        assertEquals(1L, contar("SELECT count(*) FROM lectura_descartada WHERE meter_id = 'SM-0099'"));
    }

    @Test
    void cerrarConAlgoEnColaLoEscribeEnVezDePerderlo() throws Exception {
        // Produce sin esperar a que los escritores alcancen a vaciar la cola: close() debe
        // drenar lo que quede y escribirlo, no simplemente dejarlo ahi (antes se perdia).
        Instant t = Instant.parse("2025-07-01T00:00:00Z");
        try (BuferLecturas bufer = new BuferLecturas(persistencia, (l, m) -> { }, 2000, 1)) {
            for (int i = 0; i < 1500; i++) {
                bufer.producir(lectura(String.format("SM-%04d", i % 60 + 1), "T-101", t.plusSeconds(30L * (i / 60)),
                        "NORMAL"));
            }
            // Sin esperar: close() (al salir del try-with-resources) debe encargarse del resto.
        }

        assertEquals(1500, contar("SELECT count(*) FROM lectura"), "nada se perdio al cerrar con la cola ocupada");
    }

    @Test
    void unFalloDeConexionSeDistingueDeUnaFilaMala() {
        var conexionCaida = new java.sql.SQLException("la base no responde", "08001");
        var filaMala = new java.sql.SQLException("duplicado", "23505");

        assertTrue(BuferLecturas.esFalloDeConexion(conexionCaida));
        assertTrue(BuferLecturas.esFalloDeConexion(
                new com.icesi.smartgrid.nucleo.persistencia.ErrorPersistencia("fallo", conexionCaida)));
        assertFalse(BuferLecturas.esFalloDeConexion(filaMala));
        assertFalse(BuferLecturas.esFalloDeConexion(new RuntimeException("sin causa SQL")));
    }

    @Test
    void conLaColaLlenaElProductorEsperaYLosEscritoresNoGastanCpuEnReposo() throws Exception {
        try (BuferLecturas bufer = new BuferLecturas(persistencia, (l, m) -> { }, 5, 1)) {
            Thread.sleep(300);
            // AC-13-8: en reposo los escritores estan bloqueados esperando (sin espera activa).
            boolean dormidos = Thread.getAllStackTraces().keySet().stream()
                    .filter(h -> h.getName().startsWith("escritor-lotes"))
                    .allMatch(h -> h.getState() == Thread.State.TIMED_WAITING || h.getState() == Thread.State.WAITING);
            assertTrue(dormidos);

            Instant t = Instant.parse("2025-06-01T00:00:00Z");
            for (int i = 0; i < 300; i++) {
                bufer.producir(lectura("SM-0001", "T-101", t.plusSeconds(i), "NORMAL"));
                assertTrue(bufer.enCola() <= 5, "la cola nunca pasa de su capacidad");
            }
            esperar(() -> bufer.guardadas() == 300);
        }
        assertEquals(300, contar("SELECT count(*) FROM lectura"));
    }

    // ------------------------------------------------------------------ control-idempotencia

    @Test
    void unCriticoNuevoGeneraLecturaEventoEstadoYAlarma() {
        ControlIdempotencia control = new ControlIdempotencia(persistencia);

        var alarma = control.recibir(lectura("SM-0001", "T-101", Instant.parse("2025-03-15T10:00:30Z"), "LAST_GASP"));

        assertTrue(alarma.isPresent());
        assertEquals("MT-01", alarma.get().circuitoId());
        assertEquals(1, contar("SELECT count(*) FROM lectura"));
        assertEquals(1, contar("SELECT count(*) FROM evento WHERE event_code = 'LAST_GASP'"));
        assertEquals(3, contar("SELECT count(*) FROM estado_red WHERE estado = 'CRITICO'"));
    }

    @Test
    void elReenvioDelEmisorNoDuplicaLaAlarma() {
        // AC-13-6: At-Least-Once del emisor + inbox = Exactly-Once en efecto.
        ControlIdempotencia control = new ControlIdempotencia(persistencia);
        LecturaValidada critico = lectura("SM-0002", "T-101", Instant.parse("2025-03-15T11:00:00Z"), "TAMPER_ALARM");

        assertTrue(control.recibir(critico).isPresent());
        assertTrue(control.recibir(critico).isEmpty());
        assertTrue(control.recibir(critico).isEmpty());

        assertEquals(1, contar("SELECT count(*) FROM alarma"));
        assertEquals(1, contar("SELECT count(*) FROM inbox_critico"));
        assertEquals(1, control.nuevos());
        assertEquals(2, control.duplicados());
    }

    @Test
    void siFallaElProcesamientoNoQuedaEnElInboxYElReenvioLoReintenta() {
        ControlIdempotencia control = new ControlIdempotencia(persistencia);
        LecturaValidada conTrafoInexistente = lectura("SM-0003", "T-999", Instant.parse("2025-03-15T12:00:00Z"), "LAST_GASP");

        assertThrowsAlgo(() -> control.recibir(conTrafoInexistente));

        // La transaccion se revirtio entera: el emisor lo reenviara y no se perdera como "ya visto".
        assertEquals(0, contar("SELECT count(*) FROM inbox_critico"));
        assertEquals(0, contar("SELECT count(*) FROM lectura"));
    }

    @Test
    void unReporteDeCuadrillaNoCreaLecturaSoloEventoYAlarma() {
        ControlIdempotencia control = new ControlIdempotencia(persistencia);
        LecturaValidada reporte = new LecturaValidada(
                new Datagrama("SM-0004", "T-101", "2025-06-02T08:45:00Z", 0, 0, 0, "TAMPER_ALARM"),
                "MT-01", "Comuna 2", "CUADRILLA", "sello roto");

        assertTrue(control.recibir(reporte).isPresent());

        assertEquals(0, contar("SELECT count(*) FROM lectura"));
        assertEquals("sello roto", sql.consultar("SELECT descripcion FROM evento", f -> f.getString(1)).get(0));
    }

    private static void assertThrowsAlgo(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException esperada) {
            return;
        }
        throw new AssertionError("se esperaba una excepcion");
    }
}
