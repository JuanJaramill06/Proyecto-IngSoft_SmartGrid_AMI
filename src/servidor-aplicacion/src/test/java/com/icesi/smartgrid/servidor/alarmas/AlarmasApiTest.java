package com.icesi.smartgrid.servidor.alarmas;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.icesi.smartgrid.nucleo.dominio.Alarma;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.servidor.BaseDatosEmbebida;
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

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CUC "Consultar alarmas", "Atender alarma" y "Notificar la alarma" (D-30) en el lado
 * distribuido, ya detras de {@code ProxyProteccionApi}: aqui no hay {@code POST
 * /api/datagramas} (el primer salto es ICE, D-26), asi que las alarmas se insertan directo
 * con {@link RepositorioAlarmas}, igual que las persistiria {@code consumidor-datagramas}.
 */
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

    @Autowired
    private RepositorioAlarmas alarmas;

    private long critico(String meter, String trafo, Instant ts) {
        return alarmas.registrar(Alarma.nueva(meter, trafo, ts, "LAST_GASP")).orElseThrow().id();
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
        long t101 = critico("SM-0001", "T-101", Instant.parse("2025-10-01T10:00:00Z"));

        mvc.perform(con(get("/api/alarmas"), operador).param("circuitos", "MT-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) t101)))
                .andExpect(jsonPath("$[*].circuito_id", everyItem(is("MT-01"))))
                .andExpect(jsonPath("$[*].estado", everyItem(is("NUEVA"))));
        mvc.perform(con(get("/api/alarmas"), operador).param("circuitos", "MT-99"))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) t101))));
    }

    @Test
    void atenderUnaVezDa200YLaSegundaVez409() throws Exception {
        String operador = operador("op-atiende");
        long id = critico("SM-0001", "T-101", Instant.parse("2025-10-02T10:00:00Z"));

        mvc.perform(con(patch("/api/alarmas/" + id), operador).contentType(MediaType.APPLICATION_JSON)
                        .content(atender("operador1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ATENDIDA"))
                .andExpect(jsonPath("$.atendida_por").value("operador1"));
        mvc.perform(con(patch("/api/alarmas/" + id), operador).contentType(MediaType.APPLICATION_JSON)
                        .content(atender("operador2")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("la alarma ya fue atendida por operador1"));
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
    void consultarSinSesionDa401() throws Exception {
        mvc.perform(get("/api/alarmas")).andExpect(status().isUnauthorized());
    }

    @Test
    void cicloDeVidaCompletoNuevaAtendidaNormalizada() throws Exception {
        String operador = operador("op-ciclo");
        long id = critico("SM-0304", "T-101", Instant.parse("2025-10-03T10:00:00Z"));
        String normalizar = "/api/alarmas/" + id + "/normalizada";

        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op1")))
                .andExpect(status().isConflict());
        mvc.perform(con(patch("/api/alarmas/" + id), operador).contentType(MediaType.APPLICATION_JSON)
                .content(atender("op1"))).andExpect(status().isOk());
        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op2")))
                .andExpect(status().isConflict());
        mvc.perform(con(patch(normalizar), operador).contentType(MediaType.APPLICATION_JSON).content(atender("op1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("NORMALIZADA"))
                .andExpect(jsonPath("$.normalizada_en").isString());
    }

    @Test
    void elStreamAceptaElTokenComoParametroYLaPaginaDeOperacionSeSirve() throws Exception {
        String operador = operador("op-stream");
        mvc.perform(get("/api/alarmas/stream").param("token", operador)).andExpect(status().isOk());
        mvc.perform(get("/api/alarmas/stream").param("token", "falso")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/alarmas").param("token", operador)).andExpect(status().isUnauthorized());
        mvc.perform(get("/operacion.html")).andExpect(status().isOk());
    }
}
