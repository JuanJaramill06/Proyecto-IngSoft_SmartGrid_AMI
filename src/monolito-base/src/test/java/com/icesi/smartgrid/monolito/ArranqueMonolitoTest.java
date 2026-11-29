package com.icesi.smartgrid.monolito;

import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.Validador;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo.EntradaCatalogo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** El monolito completo arranca contra PostgreSQL (embebido) y deja la red lista en memoria. */
@SpringBootTest
@AutoConfigureMockMvc
class ArranqueMonolitoTest {

    @DynamicPropertySource
    static void baseDeDatos(DynamicPropertyRegistry propiedades) {
        BaseDatosEmbebida.registrar(propiedades);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ContextoRed contexto;

    @Autowired
    private RepositorioCatalogo catalogo;

    private static Datagrama datagrama(String meterId, String transformerId, String eventCode) {
        return Datagrama.deContrato(meterId, transformerId, Instant.now(), 120.0, 0.8, 4411.13, eventCode);
    }

    @Test
    void saludDiceListoConLaRedCargadaDesdeLaBase() throws Exception {
        mvc.perform(get("/salud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("UP"))
                .andExpect(jsonPath("$.circuitos").value(2))
                .andExpect(jsonPath("$.transformadores").value(2))
                .andExpect(jsonPath("$.medidores").value(11));
    }

    @Test
    void elValidadorUsaLaTopologiaYElCatalogoDeLaBase() {
        Validador validador = contexto.exigir().validador();

        assertEquals(List.of(), validador.validar(datagrama("SM-0001", "T-101", "NORMAL")));
        assertTrue(validador.esCritico(datagrama("SM-0001", "T-101", "LAST_GASP")));
        assertFalse(validador.validar(datagrama("SM-0001", "T-999", "NORMAL")).isEmpty());
        assertEquals("MT-01", contexto.exigir().topologia().circuitoDelTransformador("T-101").orElseThrow());
    }

    @Test
    void unCambioDelCatalogoSeAplicaSinReiniciar() {
        assertFalse(contexto.exigir().catalogo().esValido("POWER_RESTORE"));

        catalogo.guardar(new EntradaCatalogo("POWER_RESTORE", "Retorno de energia", false, true));
        contexto.recargarCatalogo();

        assertTrue(contexto.exigir().catalogo().esValido("POWER_RESTORE"), "RF-33");
        assertEquals(List.of(), contexto.exigir().validador().validar(datagrama("SM-0001", "T-101", "POWER_RESTORE")));
        assertEquals(2, contexto.exigir().topologia().totalTransformadores(), "la topologia se conserva");
    }

    @Test
    void laJvmDelMonolitoCorreEnUtc() {
        // MonolitoApplication.main fija UTC; en las pruebas lo fija surefire (ver pom) para
        // que la sesion JDBC tambien quede en UTC.
        assertEquals("UTC", TimeZone.getDefault().getID());
    }
}
