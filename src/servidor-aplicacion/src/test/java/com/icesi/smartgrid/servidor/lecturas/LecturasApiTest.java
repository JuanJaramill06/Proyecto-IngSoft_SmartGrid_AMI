package com.icesi.smartgrid.servidor.lecturas;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CUC "Consultar transformadores y lecturas del piloto" (spec 08 P0, rol ANALISTA), lado
 * distribuido. Aqui no hay {@code /api/datagramas} HTTP (el primer salto es ICE, D-26): las
 * lecturas se insertan directo, igual que en otras pruebas de este modulo.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LecturasApiTest {

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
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

    @Test
    void consultarLecturasDeUnTransformadorEnUnRango() throws Exception {
        String analista = token("analista-lecturas-d", "clave-segura", "ANALISTA");
        BaseDatosEmbebida.ejecutar("INSERT INTO lectura (meter_id, transformer_id, ts, voltage_rms, active_power, "
                + "cumulative_kwh, event_code) VALUES "
                + "('SM-0001','T-101','2025-12-01T00:00:00Z',119.6,0.8,100.0,'NORMAL')");

        mvc.perform(con(get("/api/transformadores/T-101/lecturas"), analista)
                        .param("desde", "2025-12-01T00:00:00Z")
                        .param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].meter_id", hasItem("SM-0001")));
    }

    @Test
    void fechaInvalidaDa400() throws Exception {
        String analista = token("analista-lecturas-400-d", "clave-segura", "ANALISTA");

        mvc.perform(con(get("/api/transformadores/T-101/lecturas"), analista)
                        .param("desde", "no-es-una-fecha")
                        .param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinSesionODesdeOperadorDa401O403() throws Exception {
        String operador = token("operador-lecturas-d", "clave-segura", "OPERADOR");

        mvc.perform(get("/api/transformadores/T-101/lecturas")
                        .param("desde", "2025-12-01T00:00:00Z").param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/transformadores/T-101/lecturas"), operador)
                        .param("desde", "2025-12-01T00:00:00Z").param("hasta", "2025-12-02T00:00:00Z"))
                .andExpect(status().isForbidden());
    }
}
