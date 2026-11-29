package com.icesi.smartgrid.monolito.panel;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CUC "Visualizar zonas asignadas", "Consultar detalle circuito" y "Visualizar estado de la
 * red" (spec 08 P1, RF-32/RF-35b/RF-35c): un operador solo ve lo de su zona (AC-08-5).
 * Usa la topologia fija de {@link BaseDatosEmbebida}: MT-01/Comuna 2/T-101 y MT-02/Comuna 22/T-201.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PanelApiTest {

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

    private void asignar(String admin, String usuario, String circuito) throws Exception {
        mvc.perform(con(put("/api/asignaciones"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"" + usuario + "\",\"circuito\":\"" + circuito + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void zonasAsignadasSoloMuestraLosCircuitosDelOperador() throws Exception {
        String admin = token("admin-panel-zonas", "clave-admin", "ADMIN");
        String operador = token("operador-panel-zonas", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-zonas", "MT-01");

        // El estado puede no ser NORMAL si otra prueba ya genero una alarma sobre T-101/MT-01
        // (BaseDatosEmbebida es compartida por todo el modulo); lo que importa aqui es que
        // "zonas asignadas" solo trae el circuito que se le asigno a este operador.
        mvc.perform(con(get("/api/zonas/asignadas"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"))
                .andExpect(jsonPath("$[0].zona").value("Comuna 2"))
                .andExpect(jsonPath("$[0].estado").exists())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(1)));
    }

    @Test
    void detalleDeCircuitoAsignadoIncluyeSusTransformadores() throws Exception {
        String admin = token("admin-panel-detalle", "clave-admin", "ADMIN");
        String operador = token("operador-panel-detalle", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-detalle", "MT-01");

        mvc.perform(con(get("/api/circuitos/MT-01"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("MT-01"))
                .andExpect(jsonPath("$.transformadores[*].id", hasItem("T-101")));
    }

    @Test
    void detalleDeCircuitoFueraDeZonaDa403() throws Exception {
        String admin = token("admin-panel-403", "clave-admin", "ADMIN");
        String operador = token("operador-panel-403", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-403", "MT-01");

        mvc.perform(con(get("/api/circuitos/MT-02"), operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void mapaDeTransformadoresNoFiltraPorZona() throws Exception {
        String admin = token("admin-panel-mapa", "clave-admin", "ADMIN");
        String operador = token("operador-panel-mapa", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-mapa", "MT-01");

        mvc.perform(con(get("/api/mapa/transformadores"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("T-101")))
                .andExpect(jsonPath("$[*].id", hasItem("T-201")));
    }

    @Test
    void estadoPorZonaAsignadaYFueraDeZona() throws Exception {
        String admin = token("admin-panel-estado", "clave-admin", "ADMIN");
        String operador = token("operador-panel-estado", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-estado", "MT-01");

        mvc.perform(con(get("/api/estado"), operador).param("zona", "Comuna 2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"));

        mvc.perform(con(get("/api/estado"), operador).param("zona", "Comuna 22"))
                .andExpect(status().isForbidden());

        mvc.perform(con(get("/api/estado"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"));
    }

    @Test
    void sinSesionODesdeAnalistaDa401O403() throws Exception {
        String analista = token("analista-panel", "clave-segura", "ANALISTA");

        mvc.perform(get("/api/zonas/asignadas")).andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/zonas/asignadas"), analista)).andExpect(status().isForbidden());
        mvc.perform(con(get("/api/mapa/transformadores"), analista)).andExpect(status().isForbidden());
    }
}
