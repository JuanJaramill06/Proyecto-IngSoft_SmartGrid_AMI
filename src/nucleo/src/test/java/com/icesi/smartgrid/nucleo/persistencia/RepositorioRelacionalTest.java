package com.icesi.smartgrid.nucleo.persistencia;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositorioRelacionalTest {

    @Test
    void agrupaLosOchoRepositoriosSobreElMismoEjecutorSql() {
        EjecutorSql sql = new EjecutorSql(BaseDatosPrueba.nueva());

        RepositorioRelacional relacional = new RepositorioRelacional(sql);

        assertNotNull(relacional.alarmas);
        assertNotNull(relacional.balance);
        assertNotNull(relacional.cargaHistorica);
        assertNotNull(relacional.catalogo);
        assertNotNull(relacional.estadoRed);
        assertNotNull(relacional.eventos);
        assertNotNull(relacional.topologia);
        assertNotNull(relacional.usuarios);

        // Mismo EjecutorSql: una operacion por el sub-repositorio se ve reflejada en la misma base.
        String hashBcrypt = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";
        relacional.usuarios.crear("ana", hashBcrypt, "OPERADOR");
        assertTrue(relacional.usuarios.porNombre("ana").isPresent());
    }
}
