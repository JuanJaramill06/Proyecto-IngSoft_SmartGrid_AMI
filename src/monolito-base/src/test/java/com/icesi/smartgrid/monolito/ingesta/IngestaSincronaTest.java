package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.BaseDatosEmbebida;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Flujo sincrono del monolito de punta a punta (RF-10, AC-04-1) contra PostgreSQL embebido.
 * Las pruebas comparten la base: cada una usa medidores/instantes propios. Todas las
 * peticiones llevan la clave de dispositivo correcta (spec 08, {@code ProxyProteccionIngesta}
 * de {@code com.icesi.smartgrid.monolito.ingesta}); {@link #claveDeDispositivoInvalidaDa401}
 * cubre el caso sin clave.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
class IngestaSincronaTest {

    private static final String CLAVE_MEDIDORES = "clave-medidores-prueba";
    private static final String CLAVE_MACROS = "clave-macros-prueba";
    private static final String CLAVE_TERMINALES = "clave-terminales-prueba";
    private static final String CLAVE_CUADRILLAS = "clave-cuadrillas-prueba";

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
        propiedades.add("SMARTGRID_CLAVE_MEDIDORES", () -> CLAVE_MEDIDORES);
        propiedades.add("SMARTGRID_CLAVE_MACROS", () -> CLAVE_MACROS);
        propiedades.add("SMARTGRID_CLAVE_TERMINALES", () -> CLAVE_TERMINALES);
        propiedades.add("SMARTGRID_CLAVE_CUADRILLAS", () -> CLAVE_CUADRILLAS);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationEvents eventosPublicados;

    /** La clave corresponde al tipo de dispositivo que dice ser {@code meterId} (igual que ClavesDispositivo). */
    private static String claveDe(String meterId) {
        TipoDispositivo tipo = TipoDispositivo.deducir(meterId);
        if (tipo == TipoDispositivo.MACROMEDIDOR) {
            return CLAVE_MACROS;
        }
        if (tipo == TipoDispositivo.TERMINAL_CAMPO) {
            return CLAVE_TERMINALES;
        }
        return CLAVE_MEDIDORES;
    }

    private ResultActions enviar(String ruta, String json, String meterId) throws Exception {
        return mvc.perform(post(ruta).contentType(MediaType.APPLICATION_JSON)
                .header("X-Device-Key", claveDe(meterId)).content(json));
    }

    private ResultActions enviarComoCuadrilla(String ruta, String json) throws Exception {
        return mvc.perform(post(ruta).contentType(MediaType.APPLICATION_JSON)
                .header("X-Device-Key", CLAVE_CUADRILLAS).content(json));
    }

    private static String datagrama(String meter, String trafo, String ts, double voltaje, String evento) {
        return """
                {"meter_id":"%s","transformer_id":"%s","timestamp":"%s",
                 "voltage_rms":%s,"active_power":0.863,"cumulative_kwh":4411.13,"event_code":"%s"}
                """.formatted(meter, trafo, ts, voltaje, evento);
    }

    private static long contar(String sql) {
        return BaseDatosEmbebida.contar(sql);
    }

    @Test
    void unDatagramaNormalSePersisteAntesDeResponder202() throws Exception {
        enviar("/api/datagramas", datagrama("SM-0101", "T-101", "2025-01-01T00:00:30", 119.6, "NORMAL"), "SM-0101")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.nuevo").value(true))
                .andExpect(jsonPath("$.critico").value(false))
                .andExpect(jsonPath("$.alarma_id").doesNotExist());

        // Sin zona = UTC (contrato y dataset): cae en enero.
        assertEquals("lectura_2025_01", BaseDatosEmbebida.texto(
                "SELECT tableoid::regclass::text FROM lectura WHERE meter_id = 'SM-0101' AND ts = '2025-01-01T00:00:30Z'"));
        assertEquals("NORMAL", BaseDatosEmbebida.texto(
                "SELECT estado FROM estado_red WHERE entidad_tipo = 'MEDIDOR' AND entidad_id = 'SM-0101'"));
        assertEquals(0, contar("SELECT count(*) FROM evento WHERE meter_id = 'SM-0101'"));
    }

    @Test
    void reenviarElMismoDatagramaNoDuplicaNada() throws Exception {
        String json = datagrama("SM-0002", "T-101", "2025-02-01T00:00:00Z", 120.0, "NORMAL");

        enviar("/api/datagramas", json, "SM-0002").andExpect(status().isAccepted()).andExpect(jsonPath("$.nuevo").value(true));
        enviar("/api/datagramas", json, "SM-0002").andExpect(status().isAccepted()).andExpect(jsonPath("$.nuevo").value(false));

        assertEquals(1, contar("SELECT count(*) FROM lectura WHERE meter_id = 'SM-0002' AND ts = '2025-02-01T00:00:00Z'"),
                "AC-01-2");
    }

    @Test
    void unCriticoGeneraEventoEstadoYAlarmaYSeAvisa() throws Exception {
        enviar("/api/datagramas", datagrama("SM-0009", "T-201", "2025-03-15T10:00:30Z", 0.0, "LAST_GASP"), "SM-0009")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.critico").value(true))
                .andExpect(jsonPath("$.alarma_id").isNumber());

        assertEquals(1, contar("SELECT count(*) FROM lectura WHERE meter_id = 'SM-0009'"));
        assertEquals("TELEMETRIA LAST_GASP", BaseDatosEmbebida.texto(
                "SELECT origen || ' ' || event_code FROM evento WHERE meter_id = 'SM-0009'"));
        assertEquals("NUEVA", BaseDatosEmbebida.texto("SELECT estado FROM alarma WHERE meter_id = 'SM-0009'"));
        assertEquals("CRITICO CRITICO CRITICO", BaseDatosEmbebida.texto(
                "SELECT string_agg(estado, ' ' ORDER BY entidad_tipo) FROM estado_red "
                + "WHERE entidad_id IN ('SM-0009', 'T-201', 'MT-02')"));

        List<AlarmaRegistradaEvento> avisos = eventosPublicados.stream(AlarmaRegistradaEvento.class).toList();
        assertEquals(1, avisos.size(), "se avisa una vez, despues de confirmar");
        assertEquals("MT-02", avisos.get(0).alarma().circuitoId());
    }

    @Test
    void unCriticoReenviadoNoCreaOtraAlarmaNiOtroAviso() throws Exception {
        String json = datagrama("SM-0001", "T-101", "2025-04-01T12:00:00Z", 0.0, "TAMPER_ALARM");

        enviar("/api/datagramas", json, "SM-0001").andExpect(status().isAccepted());
        enviar("/api/datagramas", json, "SM-0001").andExpect(status().isAccepted()).andExpect(jsonPath("$.nuevo").value(false));

        assertEquals(1, contar("SELECT count(*) FROM alarma WHERE meter_id = 'SM-0001' AND ts = '2025-04-01T12:00Z'"));
        assertEquals(1, eventosPublicados.stream(AlarmaRegistradaEvento.class).count());
    }

    @Test
    void unEventoNoCriticoDejaAlertaSinAlarma() throws Exception {
        enviar("/api/datagramas", datagrama("SM-0002", "T-101", "2025-05-01T08:00:00Z", 95.0, "VOLTAGE_SAG"), "SM-0002")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.critico").value(false));

        assertEquals(1, contar("SELECT count(*) FROM evento WHERE meter_id = 'SM-0002' AND event_code = 'VOLTAGE_SAG'"));
        assertEquals(0, contar("SELECT count(*) FROM alarma WHERE meter_id = 'SM-0002' AND ts = '2025-05-01T08:00Z'"));
        assertEquals("ALERTA", BaseDatosEmbebida.texto(
                "SELECT estado FROM estado_red WHERE entidad_tipo = 'MEDIDOR' AND entidad_id = 'SM-0002'"));
    }

    @Test
    void unDatagramaInvalidoSeRechazaConTodosLosMotivosYNoSePersiste() throws Exception {
        // 4 motivos: transformer_id, voltage_rms, event_code, y SM-0001 (real, pero de T-101)
        // tampoco pertenece a T-999 (RF-01, Validador.medidorPerteneceATransformador).
        enviar("/api/datagramas", datagrama("SM-0001", "T-999", "2025-06-01T00:00:00Z", 500.0, "INVENTADO"), "SM-0001")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.estado").value(400))
                .andExpect(jsonPath("$.motivos", hasSize(4)))
                .andExpect(jsonPath("$.motivos", hasItem(startsWith("transformer_id no existe"))));

        assertEquals(0, contar("SELECT count(*) FROM lectura WHERE meter_id = 'SM-0001' AND ts = '2025-06-01T00:00:00Z'"));
    }

    @Test
    void camposFaltantesYTimestampMalEscritoSeReportan() throws Exception {
        enviar("/api/datagramas", """
                {"meter_id":"SM-0001","timestamp":"15/07/2025 14:00","voltage_rms":120,"event_code":"NORMAL"}
                """, "SM-0001")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos", hasItem("transformer_id es obligatorio")))
                .andExpect(jsonPath("$.motivos", hasItem("active_power es obligatorio")))
                .andExpect(jsonPath("$.motivos", hasItem("cumulative_kwh es obligatorio")))
                .andExpect(jsonPath("$.motivos", hasItem(startsWith("timestamp no es ISO-8601"))));
    }

    @Test
    void jsonMalFormadoEs400() throws Exception {
        enviar("/api/datagramas", "{\"meter_id\": \"SM-0001\", \"voltage_rms\": \"alto\"}", "SM-0001")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos[0]", startsWith("JSON invalido")));
    }

    @Test
    void overloadSoloLoPuedeReportarUnMacromedidor() throws Exception {
        enviar("/api/datagramas", datagrama("SM-0001", "T-101", "2025-07-01T00:00:00Z", 120.0, "OVERLOAD"), "SM-0001")
                .andExpect(status().isBadRequest());
        enviar("/api/datagramas", datagrama("MACRO-T-101", "T-101", "2025-07-01T00:00:00Z", 120.0, "OVERLOAD"), "MACRO-T-101")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.critico").value(true));
    }

    @Test
    void unaTerminalDeCampoQuedaComoOrigenTerminal() throws Exception {
        enviar("/api/datagramas", datagrama("TERM-001", "T-101", "2025-08-01T09:00:00Z", 120.0, "TAMPER_ALARM"), "TERM-001")
                .andExpect(status().isAccepted());

        assertEquals("TERMINAL", BaseDatosEmbebida.texto("SELECT origen FROM evento WHERE meter_id = 'TERM-001'"));
    }

    @Test
    void unReporteDeCuadrillaGuardaSuDescripcionYGeneraAlarma() throws Exception {
        enviarComoCuadrilla("/api/eventos", """
                {"meter_id":"SM-0002","transformer_id":"T-101","timestamp":"2025-09-02 08:45:00",
                 "event_code":"TAMPER_ALARM","origen":"CUADRILLA","descripcion":"sello roto / bornera manipulada"}
                """)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.critico").value(true))
                .andExpect(jsonPath("$.alarma_id").isNumber());

        assertEquals("CUADRILLA sello roto / bornera manipulada", BaseDatosEmbebida.texto(
                "SELECT origen || ' ' || descripcion FROM evento WHERE meter_id = 'SM-0002' AND ts = '2025-09-02T08:45Z'"));
        assertEquals(0, contar("SELECT count(*) FROM lectura WHERE ts = '2025-09-02T08:45Z'"), "sin medicion");
    }

    @Test
    void unEventoDeCampoInvalidoSeRechaza() throws Exception {
        enviar("/api/eventos", """
                {"meter_id":"SM-0002","transformer_id":"T-101","timestamp":"2025-09-03T00:00:00Z",
                 "event_code":"NORMAL","origen":"TELEMETRIA"}
                """, "SM-0002")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos", hasItem(startsWith("origen debe ser"))))
                .andExpect(jsonPath("$.motivos", hasItem("un evento de campo no puede ser NORMAL")));
    }

    @Test
    void claveDeDispositivoInvalidaDa401() throws Exception {
        mvc.perform(post("/api/datagramas").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Key", "clave-equivocada")
                        .content(datagrama("SM-0401", "T-101", "2025-10-10T00:00:00Z", 119.6, "NORMAL")))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/datagramas").contentType(MediaType.APPLICATION_JSON)
                        .content(datagrama("SM-0401", "T-101", "2025-10-10T00:00:00Z", 119.6, "NORMAL")))
                .andExpect(status().isUnauthorized());

        assertEquals(0, contar("SELECT count(*) FROM lectura WHERE meter_id = 'SM-0401'"));
    }

    /**
     * Sin meter_id no hay nada que autenticar (ningun tipo de dispositivo se deduce de un campo
     * vacio): el motivo real (RF-01, "meter_id es obligatorio") no debe quedar escondido detras
     * de un 401, sin importar que clave se mande.
     */
    @Test
    void sinMeterIdDa400NoUnaCredencialInvalida() throws Exception {
        mvc.perform(post("/api/datagramas").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Key", "cualquier-cosa")
                        .content("""
                                {"transformer_id":"T-101","timestamp":"2025-10-11T00:00:00Z",
                                 "voltage_rms":119.6,"active_power":0.8,"cumulative_kwh":100.0,"event_code":"NORMAL"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos", hasItem("meter_id es obligatorio")));

        mvc.perform(post("/api/eventos").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"transformer_id":"T-101","timestamp":"2025-10-11T00:00:00Z",
                                 "event_code":"TAMPER_ALARM","origen":"TERMINAL"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos", hasItem("meter_id es obligatorio")));
    }
}
