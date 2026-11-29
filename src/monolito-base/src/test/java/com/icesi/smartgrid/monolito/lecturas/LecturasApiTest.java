package com.icesi.smartgrid.monolito.lecturas;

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

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CUC "Consultar transformadores y lecturas del piloto" (spec 08 P0, rol ANALISTA). */
@SpringBootTest
@AutoConfigureMockMvc
class LecturasApiTest {

    private static final String CLAVE_MEDIDORES = "clave-medidores-lecturas";

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
        propiedades.add("SMARTGRID_CLAVE_MEDIDORES", () -> CLAVE_MEDIDORES);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private String token(String nombre, String clave, String rol) throws Exception {
        BaseDatosEmbebida.ejecutar("INSERT INTO usuario (nombre, hash_clave, rol) VALUES ('" + nombre + "', '"
                + new BCryptPasswordEncoder().encode(clave) + "', '" + rol + "')");
        String respuesta = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"" + nombre + "\",\"clave\":\"" + clave + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(respuesta).get("token").asText();
    }

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder peticion, String token) {
        return peticion.header("Authorization", "Bearer " + token);
    }

    private void insertarLectura(String meter, String ts) throws Exception {
        mvc.perform(post("/api/datagramas").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Key", CLAVE_MEDIDORES)
                        .content("""
                                {"meter_id":"%s","transformer_id":"T-101","timestamp":"%s","voltage_rms":119.6,
                                 "active_power":0.8,"cumulative_kwh":100.0,"event_code":"NORMAL"}
                                """.formatted(meter, ts)))
                .andExpect(status().isAccepted());
    }

    @Test
    void consultarLecturasDeUnTransformadorEnUnRango() throws Exception {
        String analista = token("analista-lecturas", "clave-segura", "ANALISTA");
        insertarLectura("SM-0101", "2025-12-01T00:00:00Z");
        insertarLectura("SM-0101", "2025-12-01T01:00:00Z");

        mvc.perform(con(get("/api/transformadores/T-101/lecturas"), analista)
                        .param("desde", "2025-12-01T00:00:00Z")
                        .param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].meter_id", hasItem("SM-0101")))
                .andExpect(jsonPath("$[*].transformer_id", hasItem("T-101")));
    }

    @Test
    void fechaInvalidaDa400() throws Exception {
        String analista = token("analista-lecturas-400", "clave-segura", "ANALISTA");

        mvc.perform(con(get("/api/transformadores/T-101/lecturas"), analista)
                        .param("desde", "no-es-una-fecha")
                        .param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinSesionODesdeOperadorDa401O403() throws Exception {
        String operador = token("operador-lecturas", "clave-segura", "OPERADOR");

        mvc.perform(get("/api/transformadores/T-101/lecturas")
                        .param("desde", "2025-12-01T00:00:00Z").param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/transformadores/T-101/lecturas"), operador)
                        .param("desde", "2025-12-01T00:00:00Z").param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isForbidden());
    }
}
