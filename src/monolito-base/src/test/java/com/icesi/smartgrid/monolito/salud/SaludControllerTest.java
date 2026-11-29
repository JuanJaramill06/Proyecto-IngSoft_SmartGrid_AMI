package com.icesi.smartgrid.monolito.salud;

import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.monolito.sesion.AlmacenSesiones;
import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Circuito;
import com.icesi.smartgrid.nucleo.dominio.Medidor;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Transformador;
import com.icesi.smartgrid.nucleo.dominio.Validador;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.ErrorPersistencia;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SaludController.class)
class SaludControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private EjecutorSql sql;

    @MockitoBean
    private ContextoRed contexto;

    // ProxyProteccionApi (web, HandlerInterceptor) entra en el slice y pide estos dos beans;
    // /salud no esta en sus reglas, asi que nunca se usan de verdad en estas pruebas.
    @MockitoBean
    private AlmacenSesiones sesiones;

    @MockitoBean
    private RepositorioUsuarios usuarios;

    private static ContextoRed.Estado redPequena() {
        TopologiaEnMemoria topologia = new TopologiaEnMemoria(
                List.of(new Circuito("MT-01", "Norte", "Comuna 2")),
                List.of(new Transformador("T-101", "S01", "MT-01", 3.46, -76.51, "Comuna 2")),
                List.of(new Medidor("MACRO-T-101", "T-101", true), new Medidor("SM-0001", "T-101", false)));
        CatalogoEventos catalogo = CatalogoEventos.porDefecto();
        return new ContextoRed.Estado(topologia, catalogo, new Validador(topologia, catalogo));
    }

    @Test
    void listoCuandoLaBaseRespondeYLaRedEstaCargada() throws Exception {
        when(sql.consultar(eq("SELECT 1"), any(EjecutorSql.MapeadorFila.class))).thenReturn(List.of(1));
        when(contexto.intentarCargar()).thenReturn(true);
        when(contexto.actual()).thenReturn(Optional.of(redPequena()));

        mvc.perform(get("/salud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("UP"))
                .andExpect(jsonPath("$.servicio").value("monolito-base"))
                .andExpect(jsonPath("$.baseDatos").value("UP"))
                .andExpect(jsonPath("$.red").value("CARGADA"))
                .andExpect(jsonPath("$.transformadores").value(1))
                .andExpect(jsonPath("$.medidores").value(2))
                .andExpect(jsonPath("$.eventosActivos").value(5));
    }

    @Test
    void noListoSiLaBaseNoResponde() throws Exception {
        when(sql.consultar(eq("SELECT 1"), any(EjecutorSql.MapeadorFila.class)))
                .thenThrow(new ErrorPersistencia("sin conexion", null));
        when(contexto.actual()).thenReturn(Optional.empty());

        mvc.perform(get("/salud"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.estado").value("DOWN"))
                .andExpect(jsonPath("$.baseDatos").value("DOWN"))
                .andExpect(jsonPath("$.red").value("SIN_CARGAR"));
    }

    @Test
    void noListoSiLaRedAunNoSePudoCargar() throws Exception {
        when(sql.consultar(eq("SELECT 1"), any(EjecutorSql.MapeadorFila.class))).thenReturn(List.of(1));
        when(contexto.intentarCargar()).thenReturn(false);
        when(contexto.actual()).thenReturn(Optional.empty());

        mvc.perform(get("/salud"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.baseDatos").value("UP"))
                .andExpect(jsonPath("$.red").value("SIN_CARGAR"));
    }
}
