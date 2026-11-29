package com.icesi.smartgrid.servidor.catalogo;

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

/** CUC "Administrar lista de eventos" (spec 08 P0, RF-33), lado distribuido. Misma API que el monolito (RF-13). */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogoApiTest {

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
    void listarIncluyeLosCodigosPorDefecto() throws Exception {
        String admin = token("admin-catalogo-listar-d", "clave-admin", "ADMIN");

        mvc.perform(con(get("/api/catalogo-eventos"), admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].codigo", hasItem("NORMAL")))
                .andExpect(jsonPath("$[*].codigo", hasItem("LAST_GASP")));
    }

    @Test
    void crearListarYActualizarCodigo() throws Exception {
        String admin = token("admin-catalogo-crear-d", "clave-admin", "ADMIN");

        mvc.perform(con(post("/api/catalogo-eventos"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"PHASE_LOSS\",\"descripcion\":\"perdida de fase\","
                                + "\"es_critico\":true,\"activo\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("PHASE_LOSS"));

        mvc.perform(con(get("/api/catalogo-eventos"), admin))
                .andExpect(jsonPath("$[*].codigo", hasItem("PHASE_LOSS")));

        mvc.perform(con(put("/api/catalogo-eventos/PHASE_LOSS"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"descripcion\":\"perdida de fase (editado)\",\"es_critico\":false,\"activo\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descripcion").value("perdida de fase (editado)"))
                .andExpect(jsonPath("$.es_critico").value(false));
    }

    @Test
    void crearCodigoDuplicadoDa409() throws Exception {
        String admin = token("admin-catalogo-dup-d", "clave-admin", "ADMIN");

        mvc.perform(con(post("/api/catalogo-eventos"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"EARTH_FAULT\",\"descripcion\":\"falla a tierra\","
                                + "\"es_critico\":true,\"activo\":true}"))
                .andExpect(status().isCreated());

        mvc.perform(con(post("/api/catalogo-eventos"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"EARTH_FAULT\",\"descripcion\":\"otra vez\","
                                + "\"es_critico\":true,\"activo\":true}"))
                .andExpect(status().isConflict());
    }

    @Test
    void actualizarCodigoInexistenteDa404() throws Exception {
        String admin = token("admin-catalogo-404-d", "clave-admin", "ADMIN");

        mvc.perform(con(put("/api/catalogo-eventos/NO_EXISTE"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"descripcion\":\"x\",\"es_critico\":false,\"activo\":true}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void modificarNormalDa400() throws Exception {
        String admin = token("admin-catalogo-normal-d", "clave-admin", "ADMIN");

        mvc.perform(con(put("/api/catalogo-eventos/NORMAL"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"descripcion\":\"ya no es normal\",\"es_critico\":true,\"activo\":true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinSesionODesdeOperadorDa401O403() throws Exception {
        String operador = token("operador-catalogo-d", "clave-segura", "OPERADOR");

        mvc.perform(get("/api/catalogo-eventos")).andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/catalogo-eventos"), operador)).andExpect(status().isForbidden());
    }
}
