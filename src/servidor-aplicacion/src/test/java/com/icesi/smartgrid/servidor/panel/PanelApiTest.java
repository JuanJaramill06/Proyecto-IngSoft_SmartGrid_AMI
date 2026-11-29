package com.icesi.smartgrid.servidor.panel;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CUC "Visualizar zonas asignadas", "Consultar detalle circuito" y "Visualizar estado de la
 * red" (spec 08 P1, RF-32/RF-35b/RF-35c), lado distribuido. Misma API que el monolito (RF-13).
 * Usa la unica topologia fija de {@link BaseDatosEmbebida}: MT-01/Comuna 2/T-101.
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
        String admin = token("admin-panel-zonas-d", "clave-admin", "ADMIN");
        String operador = token("operador-panel-zonas-d", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-zonas-d", "MT-01");

        // El estado puede no ser NORMAL si otra prueba ya genero una alarma sobre T-101/MT-01
        // (BaseDatosEmbebida es compartida por todo el modulo); aqui solo importa que "zonas
        // asignadas" trae el circuito que se le asigno a este operador.
        mvc.perform(con(get("/api/zonas/asignadas"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"))
                .andExpect(jsonPath("$[0].zona").value("Comuna 2"))
                .andExpect(jsonPath("$[0].estado").exists());
    }

    @Test
    void detalleDeCircuitoAsignadoIncluyeSusTransformadores() throws Exception {
        String admin = token("admin-panel-detalle-d", "clave-admin", "ADMIN");
        String operador = token("operador-panel-detalle-d", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-detalle-d", "MT-01");

        mvc.perform(con(get("/api/circuitos/MT-01"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("MT-01"))
                .andExpect(jsonPath("$.transformadores[*].id", hasItem("T-101")));
    }

    /** AC-08-5: el circuito no esta en su asignacion_zona (no hace falta que exista en la topologia). */
    @Test
    void detalleDeCircuitoFueraDeZonaDa403() throws Exception {
        String operador = token("operador-panel-403-d", "clave-segura", "OPERADOR");

        mvc.perform(con(get("/api/circuitos/MT-01"), operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void mapaDeTransformadoresNoFiltraPorZona() throws Exception {
        String operador = token("operador-panel-mapa-d", "clave-segura", "OPERADOR");

        mvc.perform(con(get("/api/mapa/transformadores"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("T-101")));
    }

    @Test
    void estadoPorZonaAsignadaYFueraDeZona() throws Exception {
        String admin = token("admin-panel-estado-d", "clave-admin", "ADMIN");
        String operador = token("operador-panel-estado-d", "clave-segura", "OPERADOR");
        asignar(admin, "operador-panel-estado-d", "MT-01");

        mvc.perform(con(get("/api/estado"), operador).param("zona", "Comuna 2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"));

        mvc.perform(con(get("/api/estado"), operador).param("zona", "zona-que-no-tiene"))
                .andExpect(status().isForbidden());

        mvc.perform(con(get("/api/estado"), operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"));
    }

    @Test
    void sinSesionODesdeAnalistaDa401O403() throws Exception {
        String analista = token("analista-panel-d", "clave-segura", "ANALISTA");

        mvc.perform(get("/api/zonas/asignadas")).andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/zonas/asignadas"), analista)).andExpect(status().isForbidden());
        mvc.perform(con(get("/api/mapa/transformadores"), analista)).andExpect(status().isForbidden());
    }
}
