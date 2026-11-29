package com.icesi.smartgrid.monolito.usuarios;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CUC "Administrar roles, usuarios y permisos" y "Asignar circuitos y zonas" (spec 08 P1),
 * ya detras de {@code ProxyProteccionApi} (RF-31/RF-35e): cada prueba inicia sesion con el
 * rol que le exige su endpoint antes de llamarlo.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UsuariosApiTest {

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    /** Crea un usuario directo en la base (igual que lo haria un ADMIN ya existente) y devuelve su token. */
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
    void crearListarYActualizarUsuario() throws Exception {
        String admin = token("admin-crear", "clave-admin", "ADMIN");

        String creado = mvc.perform(con(post("/api/usuarios"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"ana\",\"clave\":\"clave-segura\",\"rol\":\"OPERADOR\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value("ana"))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.hash_clave").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(creado).get("id").asLong();

        mvc.perform(con(get("/api/usuarios"), admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].nombre", hasItem("ana")));

        mvc.perform(con(put("/api/usuarios/" + id), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rol\":\"ANALISTA\",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("ANALISTA"))
                .andExpect(jsonPath("$.activo").value(false));

        mvc.perform(con(put("/api/usuarios/999999"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rol\":\"ANALISTA\",\"activo\":false}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void crearUsuarioSinNombreNiClaveDa400() throws Exception {
        String admin = token("admin-validacion", "clave-admin", "ADMIN");

        mvc.perform(con(post("/api/usuarios"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rol\":\"OPERADOR\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.motivos", hasItem("nombre es obligatorio")))
                .andExpect(jsonPath("$.motivos", hasItem("clave es obligatoria")));
    }

    @Test
    void sinSesionODesdeOperadorDa401O403() throws Exception {
        String operador = token("operador-sin-permiso", "clave-segura", "OPERADOR");

        mvc.perform(get("/api/usuarios")).andExpect(status().isUnauthorized());
        mvc.perform(con(get("/api/usuarios"), operador)).andExpect(status().isForbidden());
        mvc.perform(con(get("/api/usuarios"), "token-que-no-existe")).andExpect(status().isUnauthorized());
    }

    @Test
    void rolesYPermisosSeAdministran() throws Exception {
        String admin = token("admin-roles", "clave-admin", "ADMIN");

        mvc.perform(con(get("/api/roles"), admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem("ADMIN")));

        mvc.perform(con(post("/api/roles"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"SUPERVISOR\",\"descripcion\":\"supervisa zonas\"}"))
                .andExpect(status().isCreated());
        mvc.perform(con(get("/api/roles"), admin)).andExpect(jsonPath("$", hasItem("SUPERVISOR")));

        mvc.perform(con(get("/api/permisos"), admin).param("rol", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem("USUARIOS_ADMINISTRAR")));

        mvc.perform(con(post("/api/permisos"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rol\":\"SUPERVISOR\",\"permiso\":\"ESTADO_RED_CONSULTAR\"}"))
                .andExpect(status().isCreated());
        mvc.perform(con(get("/api/permisos"), admin).param("rol", "SUPERVISOR"))
                .andExpect(jsonPath("$", hasItem("ESTADO_RED_CONSULTAR")));

        mvc.perform(con(delete("/api/permisos"), admin).param("rol", "SUPERVISOR").param("permiso", "ESTADO_RED_CONSULTAR"))
                .andExpect(status().isNoContent());
        mvc.perform(con(get("/api/permisos"), admin).param("rol", "SUPERVISOR"))
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void asignarCircuitoYConsultarAsignacionPropia() throws Exception {
        String admin = token("admin-asigna", "clave-admin", "ADMIN");
        String bruno = token("bruno", "clave-segura", "OPERADOR");

        mvc.perform(con(put("/api/asignaciones"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"bruno\",\"circuito\":\"MT-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"))
                .andExpect(jsonPath("$[0].zona").value("Comuna 2"));

        // "mia" se toma de la sesion de quien llama (RF-31), no de un parametro.
        mvc.perform(con(get("/api/asignaciones/mia"), bruno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].circuito_id").value("MT-01"));
    }

    @Test
    void asignarCircuitoInexistenteDa400() throws Exception {
        String admin = token("admin-asigna-mal", "clave-admin", "ADMIN");
        token("carla", "clave-segura", "OPERADOR");

        mvc.perform(con(put("/api/asignaciones"), admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"carla\",\"circuito\":\"MT-99\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void miaSinSesionDa401() throws Exception {
        mvc.perform(get("/api/asignaciones/mia")).andExpect(status().isUnauthorized());
    }
}
