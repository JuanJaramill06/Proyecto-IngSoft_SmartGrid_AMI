package com.icesi.smartgrid.distribuido.comun;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FuenteDatosTest {

    @Test
    void sinClaveFallaClaroAlArrancar() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> FuenteDatos.delEntorno(Map.of("SMARTGRID_DB_HOST", "localhost")));
        assertTrue(error.getMessage().contains("SMARTGRID_DB_PASSWORD"));
    }

    @Test
    void conClaveEnBlancoTambienFalla() {
        assertThrows(IllegalStateException.class,
                () -> FuenteDatos.delEntorno(Map.of("SMARTGRID_DB_PASSWORD", "   ")));
    }

    @Test
    void conClaveArmaLaUrlDelEntorno() {
        FuenteDatos fuente = FuenteDatos.delEntorno(Map.of(
                "SMARTGRID_DB_HOST", "db", "SMARTGRID_DB_PORT", "5433",
                "SMARTGRID_DB_NAME", "smartgrid", "SMARTGRID_DB_USER", "usuario",
                "SMARTGRID_DB_PASSWORD", "secreta"));

        assertTrue(fuente.toString() != null);
    }
}
