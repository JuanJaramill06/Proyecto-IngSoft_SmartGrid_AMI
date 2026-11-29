package com.icesi.smartgrid.servidor.balance;

import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.Ejecucion;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.EstadoEjecucion;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.Solicitud;
import com.icesi.smartgrid.servidor.sesion.AlmacenSesiones;
import com.icesi.smartgrid.servidor.sesion.SesionActiva;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BalanceController.class)
class BalanceControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ServicioBalanceDistribuido servicio;

    @MockitoBean
    private RepositorioBalance resultados;

    // ProxyProteccionApi (web, HandlerInterceptor) entra en el slice; BalanceController SI
    // esta en sus reglas (BALANCE_EJECUTAR/BALANCE_CONSULTAR), asi que hay que simular una
    // sesion ANALISTA con permiso.
    @MockitoBean
    private AlmacenSesiones sesiones;

    @MockitoBean
    private RepositorioUsuarios usuarios;

    @BeforeEach
    void autenticada() {
        when(sesiones.porToken("token-analista")).thenReturn(
                Optional.of(new SesionActiva("token-analista", 1, "ana", "ANALISTA", Instant.now())));
        when(usuarios.tienePermiso("ana", "BALANCE_EJECUTAR")).thenReturn(true);
        when(usuarios.tienePermiso("ana", "BALANCE_CONSULTAR")).thenReturn(true);
    }

    private static MockHttpServletRequestBuilder autenticado(MockHttpServletRequestBuilder peticion) {
        return peticion.header("Authorization", "Bearer token-analista");
    }

    private Ejecucion ejecucionEnCurso() {
        return new Ejecucion(1, EstadoEjecucion.EN_CURSO, new Solicitud(null, null), Instant.now(),
                null, null, null, null, 0, 0, 0, 0, null);
    }

    @Test
    void ejecutarAceptaYDevuelveLaEjecucion() throws Exception {
        when(servicio.lanzar(any())).thenReturn(Optional.of(ejecucionEnCurso()));

        mvc.perform(autenticado(post("/api/balance/ejecutar")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("EN_CURSO"))
                .andExpect(jsonPath("$.numero").value(1));
    }

    @Test
    void ejecutarConCuerpoDeModoDemoLlegaAlServicio() throws Exception {
        when(servicio.lanzar(any())).thenReturn(Optional.of(ejecucionEnCurso()));

        mvc.perform(autenticado(post("/api/balance/ejecutar")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meses\":[1],\"transformadores\":[\"T-101\"]}"))
                .andExpect(status().isAccepted());

        verify(servicio).lanzar(new Solicitud(java.util.Set.of(1), java.util.Set.of("T-101")));
    }

    @Test
    void ejecutarDevuelve409SiYaHayUnaEnCurso() throws Exception {
        when(servicio.lanzar(any())).thenReturn(Optional.empty());

        mvc.perform(autenticado(post("/api/balance/ejecutar")))
                .andExpect(status().isConflict());
    }

    @Test
    void ejecucionDevuelve404SiNuncaSeHaCorrido() throws Exception {
        when(servicio.ultimaEjecucion()).thenReturn(Optional.empty());

        mvc.perform(autenticado(get("/api/balance/ejecucion"))).andExpect(status().isNotFound());
    }

    @Test
    void resultadosArmaElCuerpoConLasTresListas() throws Exception {
        when(resultados.transformadores(null)).thenReturn(List.of());
        when(resultados.circuitos()).thenReturn(List.of());
        when(resultados.hallazgos()).thenReturn(List.of());

        mvc.perform(autenticado(get("/api/balance/resultados")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transformadores").isArray())
                .andExpect(jsonPath("$.circuitos").isArray())
                .andExpect(jsonPath("$.hallazgos").isArray());
    }

    @Test
    void resultadosFiltraPorClase() throws Exception {
        when(resultados.transformadores(ClaseRiesgo.ALTO_RIESGO)).thenReturn(List.of());
        when(resultados.circuitos()).thenReturn(List.of());
        when(resultados.hallazgos()).thenReturn(List.of());

        mvc.perform(autenticado(get("/api/balance/resultados?clase=ALTO_RIESGO"))).andExpect(status().isOk());

        verify(resultados).transformadores(ClaseRiesgo.ALTO_RIESGO);
    }
}
