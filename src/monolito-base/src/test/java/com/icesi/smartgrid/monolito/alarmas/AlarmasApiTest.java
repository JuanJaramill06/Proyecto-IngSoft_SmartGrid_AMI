package com.icesi.smartgrid.monolito.alarmas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.icesi.smartgrid.monolito.BaseDatosEmbebida;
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

/**
 * CUC "Consultar alarmas" y "Atender alarma" contra PostgreSQL embebido, ya detras de
 * {@code ProxyProteccionApi} (ALARMAS_CONSULTAR/ALARMAS_ATENDER son del rol OPERADOR).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AlarmasApiTest {

    private static final String CLAVE_MEDIDORES = "clave-medidores-prueba";

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
        propiedades.add("SMARTGRID_CLAVE_MEDIDORES", () -> CLAVE_MEDIDORES);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    /** Envia un critico por la ingesta (sin sesion: es clave de dispositivo) y devuelve el id de la alarma. */
    private long critico(String meter, String trafo, String ts) throws Exception {
        String respuesta = mvc.perform(post("/api/datagramas").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Key", CLAVE_MEDIDORES).content("""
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

    private String operador(String nombre) throws Exception {
        BaseDatosEmbebida.ejecutar("INSERT INTO usuario (nombre, hash_clave, rol) VALUES ('" + nombre + "', '"
                + new BCryptPasswordEncoder().encode("clave-segura") + "', 'OPERADOR')");
        String respuesta = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"" + nombre + "\",\"clave\":\"clave-segura\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(respuesta).get("token").asText();
    }

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder peticion, String token) {
        return peticion.header("Authorization", "Bearer " + token);
    }

    @Test
    void consultarFiltraPorEstadoYCircuitos() throws Exception {
        String operador = operador("op-consulta");
        long norte = critico("SM-0201", "T-101", "2025-10-01T10:00:00Z");
        long sur = critico("SM-0202", "T-201", "2025-10-01T10:00:00Z");

        mvc.perform(con(get("/api/alarmas"), operador).param("circuitos", "MT-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) sur)))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) norte))))
                .andExpect(jsonPath("$[*].circuito_id", everyItem(is("MT-02"))))
                .andExpect(jsonPath("$[*].estado", everyItem(is("NUEVA"))));
        mvc.perform(con(get("/api/alarmas"), operador).param("circuitos", "MT-01,MT-02"))
                .andExpect(jsonPath("$[*].id", hasItem((int) norte)))
                .andExpect(jsonPath("$[*].id", hasItem((int) sur)));
    }

    @Test
    void atenderUnaVezDa200YLaSegundaVez409() throws Exception {
        String operador = operador("op-atiende");
        long id = critico("SM-0203", "T-101", "2025-10-02T10:00:00Z");

        mvc.perform(con(patch("/api/alarmas/" + id), operador).contentType(MediaType.APPLICATION_JSON)
                        .content(atender("operador1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ATENDIDA"))
                .andExpect(jsonPath("$.atendida_por").value("operador1"))
                .andExpect(jsonPath("$.atendida_en").isString());
        mvc.perform(con(patch("/api/alarmas/" + id), operador).contentType(MediaType.APPLICATION_JSON)
                        .content(atender("operador2")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("la alarma ya fue atendida por operador1"));

        mvc.perform(con(get("/api/alarmas"), operador).param("estado", "NUEVA"))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) id))));
        mvc.perform(con(get("/api/alarmas"), operador).param("estado", "ATENDIDA"))
                .andExpect(jsonPath("$[*].id", hasItem((int) id)));
    }

    @Test
    void atenderSinOperadorOUnaAlarmaInexistente() throws Exception {
        String operador = operador("op-validacion");

        mvc.perform(con(patch("/api/alarmas/999999"), operador).contentType(MediaType.APPLICATION_JSON)
                        .content(atender("op")))
                .andExpect(status().isNotFound());
        mvc.perform(con(patch("/api/alarmas/1"), operador).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos[0]").value("atendida_por es obligatorio"));
    }

    @Test
    void cicloDeVidaCompletoNuevaAtendidaNormalizada() throws Exception {
        String operador = operador("op-ciclo");
        long id = critico("SM-0201", "T-101", "2025-10-03T10:00:00Z");
        String normalizar = "/api/alarmas/" + id + "/normalizada";

        // R15: una NUEVA no se normaliza sin atenderla antes.
        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("la alarma debe atenderse antes de normalizarla"));

        mvc.perform(con(patch("/api/alarmas/" + id), operador).contentType(MediaType.APPLICATION_JSON)
                .content(atender("op1"))).andExpect(status().isOk());
        // S-05: solo quien la atiende la cierra.
        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op2")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("la alarma la atiende op1"));
        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("NORMALIZADA"))
                .andExpect(jsonPath("$.normalizada_en").isString());
        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("la alarma ya esta normalizada"));
        mvc.perform(con(patch("/api/alarmas/999999/normalizada"), operador).contentType(MediaType.APPLICATION_JSON)
                .content(atender("op1"))).andExpect(status().isNotFound());

        mvc.perform(con(get("/api/alarmas"), operador).param("estado", "NORMALIZADA"))
                .andExpect(jsonPath("$[*].id", hasItem((int) id)));
        mvc.perform(patch(normalizar).contentType(MediaType.APPLICATION_JSON).content(atender("op1")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void elStreamAceptaElTokenComoParametroPorqueEventSourceNoMandaEncabezados() throws Exception {
        String operador = operador("op-stream");
        mvc.perform(get("/api/alarmas/stream").param("token", operador))
                .andExpect(status().isOk());
        mvc.perform(get("/api/alarmas/stream").param("token", "no-es-un-token"))
                .andExpect(status().isUnauthorized());
        // Solo el stream: el resto de la API sigue exigiendo el encabezado.
        mvc.perform(get("/api/alarmas").param("token", operador))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void consultarSinSesionDa401() throws Exception {
        mvc.perform(get("/api/alarmas")).andExpect(status().isUnauthorized());
    }

    @Test
    void laConsolaSeSirveDesdeElMismoProceso() throws Exception {
        mvc.perform(get("/operacion.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/api/alarmas/stream")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/api/auth/login")));
        // La consola vieja (sin sesion, ya no servia desde D-32) redirige a la nueva.
        mvc.perform(get("/consola.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/operacion.html")));
    }
}
