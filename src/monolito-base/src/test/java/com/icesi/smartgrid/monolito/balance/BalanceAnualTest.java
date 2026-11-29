package com.icesi.smartgrid.monolito.balance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.icesi.smartgrid.monolito.BaseDatosEmbebida;
import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Balance anual secuencial del monolito (RF-12, AC-04-3) contra PostgreSQL embebido.
 * Usa un circuito propio (MT-03 con T-301 y T-302) para no mezclarse con otras pruebas.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BalanceAnualTest {

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private RepositorioLecturas lecturas;

    @Autowired
    private ContextoRed contexto;

    private static boolean datosCargados;
    private static boolean analistaCreado;

    /** ProxyProteccionApi exige sesion ANALISTA en /api/balance/* (RF-31/RF-35e). */
    private String tokenAnalista() throws Exception {
        if (!analistaCreado) {
            BaseDatosEmbebida.ejecutar("INSERT INTO usuario (nombre, hash_clave, rol) VALUES ('analista-balance', '"
                    + new BCryptPasswordEncoder().encode("clave-segura") + "', 'ANALISTA')");
            analistaCreado = true;
        }
        String respuesta = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"analista-balance\",\"clave\":\"clave-segura\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(respuesta).get("token").asText();
    }

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder peticion, String token) {
        return peticion.header("Authorization", "Bearer " + token);
    }

    /**
     * T-301: macro 30 582,36 y medidores 29 516,12 kWh cada mes (3,49 %, el caso de referencia).
     * T-302: 15 % de perdida en marzo, abril y mayo (hallazgo), 2 % el resto de meses con datos.
     */
    @BeforeEach
    void cargarDatosUnaVez() {
        if (datosCargados) {
            return;
        }
        BaseDatosEmbebida.ejecutar("INSERT INTO circuito VALUES ('MT-03','Circuito MT-03 Oeste','Comuna 3') "
                + "ON CONFLICT DO NOTHING");
        BaseDatosEmbebida.ejecutar("INSERT INTO transformador VALUES "
                + "('T-301','Sector-MT-03-S01','MT-03',3.45,-76.54,'Comuna 3'), "
                + "('T-302','Sector-MT-03-S02','MT-03',3.44,-76.55,'Comuna 3') ON CONFLICT DO NOTHING");
        BaseDatosEmbebida.ejecutar("INSERT INTO medidor VALUES ('MACRO-T-301','T-301',TRUE), ('SM-0311','T-301',FALSE), "
                + "('SM-0312','T-301',FALSE), ('MACRO-T-302','T-302',TRUE), ('SM-0321','T-302',FALSE) "
                + "ON CONFLICT DO NOTHING");
        contexto.recargarTodo();

        List<Datagrama> lote = new ArrayList<>();
        for (int mes = 1; mes <= 6; mes++) {
            agregarMes(lote, mes, "MACRO-T-301", "T-301", 30_582.36);
            agregarMes(lote, mes, "SM-0311", "T-301", 15_000.00);
            agregarMes(lote, mes, "SM-0312", "T-301", 14_516.12);
            boolean fuga = mes >= 3 && mes <= 5;
            agregarMes(lote, mes, "MACRO-T-302", "T-302", 1_000.0);
            agregarMes(lote, mes, "SM-0321", "T-302", fuga ? 850.0 : 980.0);
        }
        lecturas.insertarLote(lote);
        datosCargados = true;
    }

    /**
     * La base embebida es compartida por todo el modulo (una sola instancia, sin aislar por
     * clase): sin esta limpieza, MT-03/T-301/T-302 quedan despues de esta clase y rompen los
     * conteos de otras pruebas (p. ej. {@code ArranqueMonolitoTest}), segun el orden en que
     * Surefire ejecute las clases.
     */
    @AfterAll
    static void limpiarCircuitoPropio() {
        if (!datosCargados) {
            return;
        }
        BaseDatosEmbebida.ejecutar("DELETE FROM balance_mensual WHERE transformer_id IN ('T-301','T-302')");
        BaseDatosEmbebida.ejecutar("DELETE FROM balance_circuito_mensual WHERE circuito_id = 'MT-03'");
        BaseDatosEmbebida.ejecutar("DELETE FROM hallazgo_critico WHERE entidad_id IN ('T-301','T-302','MT-03')");
        BaseDatosEmbebida.ejecutar("DELETE FROM lectura WHERE meter_id IN "
                + "('MACRO-T-301','SM-0311','SM-0312','MACRO-T-302','SM-0321')");
        BaseDatosEmbebida.ejecutar("DELETE FROM medidor WHERE transformer_id IN ('T-301','T-302')");
        BaseDatosEmbebida.ejecutar("DELETE FROM transformador WHERE id IN ('T-301','T-302')");
        BaseDatosEmbebida.ejecutar("DELETE FROM circuito WHERE id = 'MT-03'");
        datosCargados = false;
    }

    /** Dos lecturas en el mes (primer y ultimo instante) cuya diferencia es la energia pedida. */
    private static void agregarMes(List<Datagrama> lote, int mes, String medidor, String trafo, double energia) {
        YearMonth ym = YearMonth.of(2025, mes);
        Instant inicio = ym.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant fin = ym.atEndOfMonth().atTime(23, 59, 30).toInstant(ZoneOffset.UTC);
        double base = mes * 100_000.0;
        lote.add(Datagrama.deContrato(medidor, trafo, inicio, 120, 0.8, base, "NORMAL"));
        lote.add(Datagrama.deContrato(medidor, trafo, fin, 120, 0.8, base + energia, "NORMAL"));
    }

    private JsonNode esperarFin(String token) throws Exception {
        long limite = System.currentTimeMillis() + 60_000;
        while (true) {
            JsonNode ejecucion = json.readTree(mvc.perform(con(get("/api/balance/ejecucion"), token))
                    .andReturn().getResponse().getContentAsString());
            if (!"EN_CURSO".equals(ejecucion.get("estado").asText())) {
                return ejecucion;
            }
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("el balance no termino a tiempo");
            }
            Thread.sleep(100);
        }
    }

    private JsonNode resultados(String query, String token) throws Exception {
        return json.readTree(mvc.perform(con(get("/api/balance/resultados" + query), token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static List<JsonNode> de(JsonNode arreglo, String campo, String valor) {
        List<JsonNode> filtrados = new ArrayList<>();
        arreglo.forEach(n -> {
            if (valor.equals(n.get(campo).asText())) {
                filtrados.add(n);
            }
        });
        return filtrados;
    }

    @Test
    void elAnoCompletoCalculaTransformadoresCircuitosYHallazgosYMideElCosto() throws Exception {
        String token = tokenAnalista();
        mvc.perform(con(post("/api/balance/ejecutar"), token)).andExpect(status().isAccepted());
        JsonNode ejecucion = esperarFin(token);

        assertEquals("COMPLETADA", ejecucion.get("estado").asText(), ejecucion.toString());
        assertTrue(ejecucion.get("duracion_ms").asLong() >= 0);
        assertTrue(ejecucion.get("cpu_ms").asLong() >= 0);
        assertTrue(ejecucion.get("memoria_pico_mb").asLong() > 0, "AC-04-3: se mide la RAM");

        JsonNode todo = resultados("", token);
        List<JsonNode> t301 = de(todo.get("transformadores"), "transformer_id", "T-301");
        assertEquals(6, t301.size());
        t301.forEach(r -> {
            assertEquals(3.49, r.get("perdida_pct").asDouble(), 0.05, "AC-02-2 en todos los meses");
            assertEquals("NORMAL", r.get("clase").asText());
        });

        List<JsonNode> riesgo = de(resultados("?clase=ALTO_RIESGO", token).get("transformadores"), "transformer_id", "T-302");
        assertEquals(List.of(3, 4, 5), riesgo.stream().map(r -> r.get("mes").asInt()).toList());

        // MT-03 = T-301 + T-302: en marzo (30 582,36 + 1 000) - (29 516,12 + 850) = 1 216,24 kWh.
        JsonNode marzo = de(todo.get("circuitos"), "circuito_id", "MT-03").stream()
                .filter(c -> c.get("mes").asInt() == 3).findFirst().orElseThrow();
        assertEquals(1_216.24, marzo.get("perdida_kwh").asDouble(), 1e-6);

        List<JsonNode> hallazgo = de(todo.get("hallazgos"), "entidad_id", "T-302");
        assertEquals(1, hallazgo.size(), todo.get("hallazgos").toString());
        assertEquals(3, hallazgo.get(0).get("mes_inicio").asInt());
        assertEquals(5, hallazgo.get(0).get("mes_fin").asInt());

        // Modo demo (RF-24b): solo T-301 en enero; no toca los hallazgos del ano completo.
        mvc.perform(con(post("/api/balance/ejecutar"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meses\":[1],\"transformadores\":[\"T-301\"]}"))
                .andExpect(status().isAccepted());
        JsonNode demo = esperarFin(token);
        assertEquals("COMPLETADA", demo.get("estado").asText());
        assertEquals(1, demo.get("transformadores_calculados").asInt());
        assertEquals(1, de(resultados("", token).get("hallazgos"), "entidad_id", "T-302").size());
    }

    @Test
    void sinEjecucionesLaConsultaDeEstadoNoFalla() throws Exception {
        String token = tokenAnalista();
        mvc.perform(con(get("/api/balance/resultados?clase=NORMAL"), token)).andExpect(status().isOk());
        mvc.perform(con(get("/api/balance/resultados?clase=INVENTADA"), token)).andExpect(status().isBadRequest());
    }
}
