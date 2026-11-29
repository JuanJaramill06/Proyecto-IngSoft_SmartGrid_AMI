package com.icesi.smartgrid.nucleo.persistencia;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Dead-letter real (13 §5, RF-30b): una tabla, no un topico IceStorm sin suscriptor. */
class RepositorioLecturaDescartadaTest {

    @Test
    void guardaUnaDescartadaYSePuedeContar() {
        EjecutorSql sql = new EjecutorSql(BaseDatosPrueba.nueva());
        RepositorioLecturaDescartada repositorio = new RepositorioLecturaDescartada(sql);

        repositorio.guardar("SM-0001", "T-999", "2025-03-15T10:00:00Z", 500.0, 0.8, 4411.13, "INVENTADO",
                "transformer_id no existe", "", "", "TELEMETRIA", "");

        assertEquals(1, repositorio.contar());
        assertEquals("transformer_id no existe", sql.consultar(
                "SELECT motivo FROM lectura_descartada WHERE meter_id = 'SM-0001'", f -> f.getString(1)).get(0));
    }

    @Test
    void sinSqlNoConstruye() {
        assertThrows(IllegalArgumentException.class, () -> new RepositorioLecturaDescartada(null));
    }
}
