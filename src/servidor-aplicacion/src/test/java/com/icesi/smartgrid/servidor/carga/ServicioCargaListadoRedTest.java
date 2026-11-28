package com.icesi.smartgrid.servidor.carga;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import com.icesi.smartgrid.servidor.carga.ServicioCargaListadoRed.Resultado;
import com.icesi.smartgrid.servidor.red.ContextoRed;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@code psql} no esta disponible en una corrida de pruebas normal (ni el host "localhost"
 * en el puerto 1 tiene nada escuchando): sirve igual para probar la ruta de error de
 * {@link ServicioCargaListadoRed#ejecutar()} sin necesitar Postgres real ni mockear
 * {@code ProcessBuilder}. {@link ContextoRed#recargar()} nunca deberia llamarse si {@code psql}
 * fallo antes.
 */
class ServicioCargaListadoRedTest {

    @Test
    void siPsqlFallaDevuelveElResultadoConElError() {
        ContextoRed contexto = mock(ContextoRed.class);
        ServicioCargaListadoRed servicio = new ServicioCargaListadoRed(
                contexto, "localhost", "1", "smartgrid", "smartgrid", "", "db/cargas");

        Resultado resultado = servicio.ejecutar();

        assertFalse(resultado.exito());
        assertNotNull(resultado.error());
        assertEquals(0, resultado.circuitos());
        verify(contexto, never()).recargar();
    }

    @Test
    void siElScriptNoExisteDevuelveElResultadoConElError() {
        ContextoRed contexto = mock(ContextoRed.class);
        ServicioCargaListadoRed servicio = new ServicioCargaListadoRed(
                contexto, "localhost", "1", "smartgrid", "smartgrid", "", "no-existe-esta-carpeta");

        Resultado resultado = servicio.ejecutar();

        assertFalse(resultado.exito());
        assertNotNull(resultado.error());
        verify(contexto, never()).recargar();
    }

    @Test
    void repositorioTopologiaNoSeToca() {
        RepositorioTopologia topologia = mock(RepositorioTopologia.class);
        ContextoRed contexto = new ContextoRed(topologia);
        ServicioCargaListadoRed servicio = new ServicioCargaListadoRed(
                contexto, "localhost", "1", "smartgrid", "smartgrid", "", "db/cargas");

        servicio.ejecutar();

        verify(topologia, never()).cargar();
    }
}
