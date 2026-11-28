package com.icesi.smartgrid.monolito.alarmas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.icesi.smartgrid.monolito.BaseDatosEmbebida;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CUC "Consultar alarmas" y "Atender alarma" contra PostgreSQL embebido. */
@SpringBootTest
@AutoConfigureMockMvc
class AlarmasApiTest {

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    /** Envia un critico por la ingesta y devuelve el id de la alarma creada. */
    private long critico(String meter, String trafo, String ts) throws Exception {
        String respuesta = mvc.perform(post("/api/datagramas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"meter_id":"%s","transformer_id":"%s","timestamp":"%s","voltage_rms":0,
                         "active_power":0,"cumulative_kwh":10,"event_code":"LAST_GASP"}""".formatted(meter, trafo, ts)))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        JsonNode cuerpo = json.readTree(respuesta);
        return cuerpo.get("alarma_id").asLong();
    }

    private String atender(String operador) {
        return "{\"atendida_por\":\"" + operador + "\"}";
    }

    @Test
    void consultarFiltraPorEstadoYCircuitos() throws Exception {
        long norte = critico("SM-0201", "T-101", "2025-10-01T10:00:00Z");
        long sur = critico("SM-0202", "T-201", "2025-10-01T10:00:00Z");

        mvc.perform(get("/api/alarmas").param("circuitos", "MT-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) sur)))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) norte))))
                .andExpect(jsonPath("$[*].circuito_id", everyItem(is("MT-02"))))
                .andExpect(jsonPath("$[*].estado", everyItem(is("NUEVA"))));
        mvc.perform(get("/api/alarmas").param("circuitos", "MT-01,MT-02"))
                .andExpect(jsonPath("$[*].id", hasItem((int) norte)))
                .andExpect(jsonPath("$[*].id", hasItem((int) sur)));
    }

    @Test
    void atenderUnaVezDa200YLaSegundaVez409() throws Exception {
        long id = critico("SM-0203", "T-101", "2025-10-02T10:00:00Z");

        mvc.perform(patch("/api/alarmas/" + id).contentType(MediaType.APPLICATION_JSON).content(atender("operador1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ATENDIDA"))
                .andExpect(jsonPath("$.atendida_por").value("operador1"))
                .andExpect(jsonPath("$.atendida_en").isString());
        mvc.perform(patch("/api/alarmas/" + id).contentType(MediaType.APPLICATION_JSON).content(atender("operador2")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("la alarma ya fue atendida por operador1"));

        mvc.perform(get("/api/alarmas").param("estado", "NUEVA"))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) id))));
        mvc.perform(get("/api/alarmas").param("estado", "ATENDIDA"))
                .andExpect(jsonPath("$[*].id", hasItem((int) id)));
    }

    @Test
    void atenderSinOperadorOUnaAlarmaInexistente() throws Exception {
        mvc.perform(patch("/api/alarmas/999999").contentType(MediaType.APPLICATION_JSON).content(atender("op")))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/alarmas/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos[0]").value("atendida_por es obligatorio"));
    }

    @Test
    void laConsolaSeSirveDesdeElMismoProceso() throws Exception {
        mvc.perform(get("/consola.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/api/alarmas/stream")));
    }
}
