package com.icesi.smartgrid.monolito.sesion;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CUC "Iniciar sesion" y "Cerrar sesion" (spec 08 P0, RF-31/RF-31b, QAW-3). */
@SpringBootTest
@AutoConfigureMockMvc
class AuthApiTest {

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
    }

    @Autowired
    private MockMvc mvc;

    private void crearUsuario(String nombre, String clave, String rol) {
        BaseDatosEmbebida.ejecutar("INSERT INTO usuario (nombre, hash_clave, rol) VALUES ('" + nombre + "', '"
                + new BCryptPasswordEncoder().encode(clave) + "', '" + rol + "')");
    }

    private String login(String nombre, String clave) {
        return "{\"nombre\":\"" + nombre + "\",\"clave\":\"" + clave + "\"}";
    }

    @Test
    void loginConCredencialesValidasDaUnToken() throws Exception {
        crearUsuario("login-ok", "clave-correcta", "OPERADOR");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login("login-ok", "clave-correcta")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.nombre").value("login-ok"))
                .andExpect(jsonPath("$.rol").value("OPERADOR"));
    }

    @Test
    void loginConClaveIncorrectaDa401() throws Exception {
        crearUsuario("login-mal", "clave-correcta", "OPERADOR");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login("login-mal", "clave-incorrecta")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.motivos[0]").value("usuario o clave invalidos"));
    }

    @Test
    void loginDeUnUsuarioInexistenteDa401SinRevelarNada() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login("no-existe-" + System.nanoTime(), "cualquiera")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cincoIntentosFallidosConsecutivosBloqueanLaCuenta() throws Exception {
        String nombre = "bloqueo-" + System.nanoTime();
        crearUsuario(nombre, "clave-correcta", "OPERADOR");

        for (int i = 0; i < 4; i++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(login(nombre, "clave-mala")))
                    .andExpect(status().isUnauthorized());
        }
        // El 5.o intento fallido bloquea la cuenta (QAW-3).
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login(nombre, "clave-mala")))
                .andExpect(status().isUnauthorized());

        // Ahora ni con la clave correcta entra: la cuenta quedo bloqueada.
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login(nombre, "clave-correcta")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginSinNombreNiClaveDa400() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void logoutSiempreRespondeSinContenidoAunqueElTokenNoExista() throws Exception {
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer token-que-no-existe"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }
}
