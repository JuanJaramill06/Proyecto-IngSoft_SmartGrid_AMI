package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;
import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Circuito;
import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;
import com.icesi.smartgrid.nucleo.dominio.Medidor;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Transformador;
import com.icesi.smartgrid.nucleo.dominio.Validador;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Receptor sin red: Proxy de proteccion (13 §1) + servicio real (validar, enriquecer, entregar). */
class ReceptorIngestaTest {

    private static final Instant AHORA = Instant.parse("2025-03-15T10:00:00Z");

    /** Entrega en memoria: registra a donde fue cada lectura. */
    private static final class EntregaFalsa implements Entrega {
        final List<LecturaValidada> lecturas = new CopyOnWriteArrayList<>();
        final List<LecturaValidada> criticos = new CopyOnWriteArrayList<>();
        boolean saturada;

        @Override
        public void publicarLectura(LecturaValidada lectura) {
            if (saturada) {
                throw new Saturado("cola llena");
            }
            lecturas.add(lectura);
        }

        @Override
        public void entregarCritico(LecturaValidada lectura) {
            if (saturada) {
                throw new Saturado("outbox inaccesible");
            }
            criticos.add(lectura);
        }
    }

    private EntregaFalsa entrega;
    private ServicioIngestaReal real;
    private ProxyProteccionIngesta receptor;

    @BeforeEach
    void armarReceptor() {
        TopologiaEnMemoria topologia = new TopologiaEnMemoria(
                List.of(new Circuito("MT-01", "Norte", "Comuna 2 (Granada)")),
                List.of(new Transformador("T-101", "S01", "MT-01", 3.46, -76.51, "Comuna 2 (Granada)")),
                List.of(new Medidor("MACRO-T-101", "T-101", true), new Medidor("SM-0001", "T-101", false)));
        Validador validador = new Validador(topologia, CatalogoEventos.porDefecto(), () -> AHORA);
        entrega = new EntregaFalsa();
        real = new ServicioIngestaReal(() -> new ServicioIngestaReal.Red(topologia, validador), entrega);
        ClavesDispositivo claves = new ClavesDispositivo(Map.of(
                TipoDispositivo.SMART_METER, "clave-sm",
                TipoDispositivo.MACROMEDIDOR, "clave-macro",
                TipoDispositivo.TERMINAL_CAMPO, "clave-term"), "clave-cuadrilla");
        receptor = new ProxyProteccionIngesta(real, claves);
    }

    private static Datagrama datagrama(String meter, String trafo, String ts, double voltaje, String evento) {
        return new Datagrama(meter, trafo, ts, voltaje, 0.8, 4411.13, evento);
    }

    private static Datagrama normal() {
        return datagrama("SM-0001", "T-101", "2025-03-15T09:59:30", 119.6, "NORMAL");
    }

    @Nested
    class ProxyDeProteccion {

        @Test
        void sinCredencialEs401YElOriginalNoSeEjecuta() {
            // AC-13-1: peticion sin credencial -> 401 y el Original no corre (prueba con contador).
            Respuesta sinClave = receptor.enviarDatagrama("", normal());
            Respuesta claveEquivocada = receptor.enviarDatagrama("adivinanza", normal());

            assertEquals(401, sinClave.codigo);
            assertEquals(401, claveEquivocada.codigo);
            assertEquals(2, receptor.rechazadosSinCredencial());
            assertEquals(0, receptor.delegados());
            assertTrue(entrega.lecturas.isEmpty());
        }

        @Test
        void laClaveDebeSerDelTipoDeDispositivoQueDiceSer() {
            // Un medidor con la clave de macromedidor no pasa, aunque la clave exista.
            assertEquals(401, receptor.enviarDatagrama("clave-macro", normal()).codigo);
            assertEquals(202, receptor.enviarDatagrama("clave-sm", normal()).codigo);
            assertEquals(401, receptor.enviarDatagrama("clave-sm",
                    datagrama("XYZ-1", "T-101", "2025-03-15T09:59:30", 120, "NORMAL")).codigo,
                    "un meter_id que no es de ningun tipo no tiene clave");
        }

        @Test
        void unaCuadrillaUsaSuPropiaClave() {
            Datagrama reporte = datagrama("SM-0001", "T-101", "2025-03-15 08:45:00", 0, "TAMPER_ALARM");

            assertEquals(401, receptor.enviarEvento("clave-sm", reporte, "CUADRILLA", "sello roto").codigo);
            assertEquals(202, receptor.enviarEvento("clave-cuadrilla", reporte, "CUADRILLA", "sello roto").codigo);
        }

        @Test
        void sinClavesConfiguradasNadiePasa() {
            ProxyProteccionIngesta sinClaves = new ProxyProteccionIngesta(real, ClavesDispositivo.delEntorno(Map.of()));

            assertEquals(401, sinClaves.enviarDatagrama("", normal()).codigo);
            assertEquals(401, sinClaves.enviarDatagrama("cualquiera", normal()).codigo);
        }

        /**
         * Sin meter_id no hay nada que autenticar: el motivo real (RF-01, "meter_id es
         * obligatorio") no debe quedar escondido detras de un 401, sin importar la clave.
         */
        @Test
        void sinMeterIdPasaAlOriginalQueDa400NoUnaCredencialInvalida() {
            Datagrama sinMeterId = datagrama("", "T-101", "2025-03-15T09:59:30", 119.6, "NORMAL");

            Respuesta r = receptor.enviarDatagrama("cualquier-cosa", sinMeterId);

            assertEquals(400, r.codigo);
            assertTrue(List.of(r.motivos).contains("meter_id es obligatorio"));
            assertEquals(0, receptor.rechazadosSinCredencial());
            assertEquals(1, receptor.delegados());
        }
    }

    @Nested
    class ServicioReal {

        @Test
        void unaLecturaNormalSeEnriqueceYSePublicaSinEsperarLaBase() {
            Respuesta r = receptor.enviarDatagrama("clave-sm", normal());

            assertEquals(202, r.codigo);
            assertFalse(r.critico);
            LecturaValidada publicada = entrega.lecturas.get(0);
            assertEquals("MT-01", publicada.circuitoId, "RF-01b");
            assertEquals("Comuna 2 (Granada)", publicada.zona);
            assertEquals("TELEMETRIA", publicada.origen);
            assertEquals("2025-03-15T09:59:30Z", publicada.datagrama.timestamp, "sin zona = UTC, normalizado");
            assertTrue(entrega.criticos.isEmpty());
        }

        @Test
        void unCriticoVaPorLaEntregaFiable() {
            Respuesta r = receptor.enviarDatagrama("clave-sm",
                    datagrama("SM-0001", "T-101", "2025-03-15T09:59:30Z", 0, "LAST_GASP"));

            assertEquals(202, r.codigo);
            assertTrue(r.critico);
            assertEquals(1, entrega.criticos.size());
            assertTrue(entrega.lecturas.isEmpty(), "un critico no va por el topico de lecturas");
        }

        @Test
        void unEventoNoCriticoVaPorElTopicoDeLecturas() {
            receptor.enviarDatagrama("clave-sm", datagrama("SM-0001", "T-101", "2025-03-15T09:59:30Z", 95, "VOLTAGE_SAG"));

            assertEquals(1, entrega.lecturas.size());
        }

        @Test
        void unaTerminalQuedaComoOrigenTerminal() {
            receptor.enviarDatagrama("clave-term",
                    datagrama("TERM-001", "T-101", "2025-03-15T09:59:30Z", 120, "TAMPER_ALARM"));

            assertEquals("TERMINAL", entrega.criticos.get(0).origen);
        }

        @Test
        void unInvalidoEs400ConTodosLosMotivosYNoSeEntrega() {
            Respuesta r = receptor.enviarDatagrama("clave-sm",
                    datagrama("SM-0001", "T-999", "2025-03-15T09:59:30Z", 500, "INVENTADO"));

            assertEquals(400, r.codigo);
            // 4 motivos: transformer_id, voltage_rms, event_code, y SM-0001 (real, de otro
            // transformador) tampoco pertenece a T-999 (RF-01).
            assertEquals(4, r.motivos.length, String.join(" | ", r.motivos));
            assertTrue(entrega.lecturas.isEmpty() && entrega.criticos.isEmpty());
        }

        @Test
        void camposFaltantesYFechaMalEscrita() {
            Respuesta r = receptor.enviarDatagrama("clave-sm", new Datagrama("SM-0001", "", "15/07/2025 14:00",
                    120, 0.8, 1, "NORMAL"));

            assertEquals(400, r.codigo);
            assertTrue(List.of(r.motivos).contains("transformer_id es obligatorio"));
            assertTrue(List.of(r.motivos).stream().anyMatch(m -> m.startsWith("timestamp no es ISO-8601")));
        }

        @Test
        void unEventoDeCampoInvalido() {
            Respuesta r = receptor.enviarEvento("clave-term",
                    datagrama("TERM-001", "T-101", "2025-03-15T09:59:30Z", 0, "NORMAL"), "TELEMETRIA", null);

            assertEquals(400, r.codigo);
            assertTrue(List.of(r.motivos).contains("un evento de campo no puede ser NORMAL"));
            assertTrue(List.of(r.motivos).stream().anyMatch(m -> m.startsWith("origen debe ser")));
        }

        @Test
        void unReporteDeCuadrillaConservaSuDescripcion() {
            receptor.enviarEvento("clave-cuadrilla",
                    datagrama("SM-0001", "T-101", "2025-03-15 08:45:00", 0, "TAMPER_ALARM"), "CUADRILLA",
                    "sello roto / bornera manipulada");

            LecturaValidada reporte = entrega.criticos.get(0);
            assertEquals("CUADRILLA", reporte.origen);
            assertEquals("sello roto / bornera manipulada", reporte.descripcion);
        }

        @Test
        void siLaEntregaEstaSaturadaResponde503ParaQueElDispositivoReintente() {
            entrega.saturada = true;

            Respuesta normal = receptor.enviarDatagrama("clave-sm", normal());
            Respuesta critico = receptor.enviarDatagrama("clave-sm",
                    datagrama("SM-0001", "T-101", "2025-03-15T09:59:30Z", 0, "LAST_GASP"));

            assertEquals(503, normal.codigo);
            assertEquals(503, critico.codigo);
            assertTrue(critico.critico);
            assertArrayEquals(new String[]{"receptor saturado, reintente: outbox inaccesible"}, critico.motivos);
        }
    }
}
