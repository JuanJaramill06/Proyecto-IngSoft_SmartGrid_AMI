package com.icesi.smartgrid.servidor.balance;

import com.icesi.smartgrid.distribuido.contrato.EjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.EstadoEjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.ServicioAnaliticaPrx;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.EstadoEjecucion;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.Solicitud;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ServicioBalanceDistribuido} en aislamiento: ya no calcula nada el mismo, solo es un
 * cliente ICE de {@code maestro-analitica} (D-20/D-21), asi que basta un {@link ServicioAnaliticaPrx}
 * de Mockito para probar su maquina de estados (candado de una sola ejecucion a la vez, mapeo
 * EjecucionBalance -> Ejecucion). El maestro real (orquestacion + Broker) tiene sus propias
 * pruebas en {@code arquitectura-distribuida} ({@code ServicioAnaliticaIceTest}, {@code IceGridMaestroTest}).
 */
class ServicioBalanceDistribuidoTest {

    private ServicioAnaliticaPrx maestro;

    @BeforeEach
    void dobles() {
        maestro = mock(ServicioAnaliticaPrx.class);
    }

    private ServicioBalanceDistribuido servicio() {
        return new ServicioBalanceDistribuido(maestro, 2025);
    }

    private static EjecucionBalance ejecucion(long numero, EstadoEjecucionBalance estado) {
        return new EjecucionBalance(numero, estado, "2025-01-01T00:00:00Z", "", 0, 0, 0, 0, 0, 0, 0, null);
    }

    @Test
    void lanzarPideAlMaestroYDevuelveLaEjecucionIniciada() {
        when(maestro.obtenerUltimaEjecucion()).thenReturn(ejecucion(0, EstadoEjecucionBalance.SinEjecucion));
        when(maestro.ejecutarAnio(eq(2025), any(), any())).thenReturn(ejecucion(1, EstadoEjecucionBalance.EnCurso));
        ServicioBalanceDistribuido servicio = servicio();

        var ejecucion = servicio.lanzar(new Solicitud(null, null)).orElseThrow();

        assertEquals(1, ejecucion.numero());
        assertEquals(EstadoEjecucion.EN_CURSO, ejecucion.estado());
    }

    @Test
    void siYaHayUnaEnCursoLanzarDevuelveVacioYNoLlamaAEjecutarAnio() {
        when(maestro.obtenerUltimaEjecucion()).thenReturn(ejecucion(1, EstadoEjecucionBalance.EnCurso));
        ServicioBalanceDistribuido servicio = servicio();

        assertTrue(servicio.lanzar(new Solicitud(null, null)).isEmpty());
        verify(maestro, never()).ejecutarAnio(anyInt(), any(), any());
    }

    @Test
    void ultimaEjecucionMapeaCompletadaConSuSolicitud() {
        when(maestro.obtenerUltimaEjecucion()).thenReturn(ejecucion(0, EstadoEjecucionBalance.SinEjecucion))
                .thenReturn(completa(5));
        when(maestro.ejecutarAnio(eq(2025), any(), any())).thenReturn(ejecucion(5, EstadoEjecucionBalance.EnCurso));
        ServicioBalanceDistribuido servicio = servicio();
        servicio.lanzar(new Solicitud(Set.of(1), Set.of("T-101"))).orElseThrow();

        var fin = servicio.ultimaEjecucion().orElseThrow();

        assertEquals(EstadoEjecucion.COMPLETADA, fin.estado());
        assertEquals(Set.of(1), fin.solicitud().meses());
        assertEquals(2, fin.transformadoresCalculados());
    }

    private static EjecucionBalance completa(long numero) {
        return new EjecucionBalance(numero, EstadoEjecucionBalance.Completada, "2025-01-01T00:00:00Z",
                "2025-01-01T00:00:05Z", 5000, 100, 64, 2, 1, 0, 0, null);
    }

    @Test
    void sinNingunaEjecucionUltimaEjecucionQuedaVacia() {
        when(maestro.obtenerUltimaEjecucion()).thenReturn(ejecucion(0, EstadoEjecucionBalance.SinEjecucion));

        assertTrue(servicio().ultimaEjecucion().isEmpty());
    }
}
