package com.icesi.smartgrid.servidor.carga;

import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Carga;
import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Estado;
import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Solicitud;
import com.icesi.smartgrid.servidor.carga.ServicioCargaListadoRed.Resultado;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CargaController.class)
class CargaControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ServicioCargaListadoRed listadoRed;

    @MockitoBean
    private ServicioCargaHistoricos historicos;

    private Carga cargaEnCurso() {
        return new Carga(1, Estado.EN_CURSO, "lecturas_2025_01.csv", 1, Instant.now(), null, 0, 0, null);
    }

    @Test
    void listadoRedDevuelve200ConLosContadoresSiSalioBien() throws Exception {
        when(listadoRed.ejecutar()).thenReturn(new Resultado(true, 2, 5, 10, null));

        mvc.perform(post("/api/admin/carga/listado-red"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.circuitos").value(2))
                .andExpect(jsonPath("$.transformadores").value(5))
                .andExpect(jsonPath("$.medidores").value(10));
    }

    @Test
    void listadoRedDevuelve502SiPsqlFallo() throws Exception {
        when(listadoRed.ejecutar()).thenReturn(new Resultado(false, 0, 0, 0, "psql termino con codigo 1"));

        mvc.perform(post("/api/admin/carga/listado-red"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value("psql termino con codigo 1"));
    }

    @Test
    void historicosAceptaYDevuelveLaCarga() throws Exception {
        when(historicos.lanzar(any())).thenReturn(Optional.of(cargaEnCurso()));

        mvc.perform(post("/api/admin/carga/historicos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"archivo\":\"/datos/lecturas_2025_01.csv\",\"mes\":1}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("EN_CURSO"));

        verify(historicos).lanzar(new Solicitud("/datos/lecturas_2025_01.csv", 1));
    }

    @Test
    void historicosDevuelve409SiYaHayUnaEnCurso() throws Exception {
        when(historicos.lanzar(any())).thenReturn(Optional.empty());

        mvc.perform(post("/api/admin/carga/historicos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"archivo\":\"/datos/lecturas_2025_01.csv\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void estadoHistoricosDevuelveLaUltimaCarga() throws Exception {
        when(historicos.ultimaCarga()).thenReturn(Optional.of(cargaEnCurso()));

        mvc.perform(get("/api/admin/carga/historicos/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivo").value("lecturas_2025_01.csv"));
    }

    @Test
    void estadoHistoricosDevuelve404SiNuncaSeHaCargado() throws Exception {
        when(historicos.ultimaCarga()).thenReturn(Optional.empty());

        mvc.perform(get("/api/admin/carga/historicos/estado")).andExpect(status().isNotFound());
    }
}
