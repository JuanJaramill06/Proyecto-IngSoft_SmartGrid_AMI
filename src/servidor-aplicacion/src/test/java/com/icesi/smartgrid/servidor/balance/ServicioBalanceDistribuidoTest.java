package com.icesi.smartgrid.servidor.balance;

import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.EstadoEjecucion;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.Solicitud;
import com.icesi.smartgrid.servidor.red.ContextoRed;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Orquestacion de {@link ServicioBalanceDistribuido} en aislamiento (sin base de datos real):
 * con una topologia vacia, {@code MaestroAnalitica} no tiene tareas que repartir, asi que la
 * ejecucion completa de inmediato y deja ver la maquina de estados (EN_CURSO/COMPLETADA/
 * FALLIDA, el candado de una sola ejecucion a la vez, y cuando se reemplazan los hallazgos).
 */
class ServicioBalanceDistribuidoTest {

    private static final TopologiaEnMemoria TOPOLOGIA_VACIA =
            new TopologiaEnMemoria(List.of(), List.of(), List.of());

    private ContextoRed contexto;
    private RepositorioLecturas lecturas;
    private RepositorioBalance balance;

    @BeforeEach
    void dobles() {
        contexto = mock(ContextoRed.class);
        lecturas = mock(RepositorioLecturas.class);
        balance = mock(RepositorioBalance.class);
        when(contexto.exigir()).thenReturn(TOPOLOGIA_VACIA);
        when(lecturas.extremosDelMes(any())).thenReturn(List.of());
    }

    private ServicioBalanceDistribuido servicio() {
        return new ServicioBalanceDistribuido(contexto, lecturas, balance, 2025, 2);
    }

    private ServicioBalanceDistribuido.Ejecucion esperarFin(ServicioBalanceDistribuido servicio) throws InterruptedException {
        long limite = System.currentTimeMillis() + 5_000;
        while (true) {
            ServicioBalanceDistribuido.Ejecucion actual = servicio.ultimaEjecucion().orElseThrow();
            if (actual.estado() != EstadoEjecucion.EN_CURSO) {
                return actual;
            }
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("el balance no termino a tiempo");
            }
            Thread.sleep(20);
        }
    }

    @Test
    void unaSolicitudCompletaTerminaCompletadaYReemplazaHallazgos() throws InterruptedException {
        ServicioBalanceDistribuido servicio = servicio();

        servicio.lanzar(new Solicitud(null, null)).orElseThrow();
        ServicioBalanceDistribuido.Ejecucion fin = esperarFin(servicio);

        assertEquals(EstadoEjecucion.COMPLETADA, fin.estado());
        assertEquals(0, fin.transformadoresCalculados());
        assertNotNull(fin.duracionMs());
        verify(balance).reemplazarHallazgos(any());
    }

    @Test
    void unaSolicitudParcialNoReemplazaHallazgos() throws InterruptedException {
        ServicioBalanceDistribuido servicio = servicio();

        servicio.lanzar(new Solicitud(Set.of(1), Set.of("T-101"))).orElseThrow();
        esperarFin(servicio);

        verify(balance, never()).reemplazarHallazgos(any());
    }

    @Test
    void siYaHayUnaEnCursoLanzarDevuelveVacio() throws InterruptedException {
        CountDownLatch retenerTopologia = new CountDownLatch(1);
        when(contexto.exigir()).thenAnswer(invocacion -> {
            retenerTopologia.await();
            return TOPOLOGIA_VACIA;
        });
        ServicioBalanceDistribuido servicio = servicio();

        servicio.lanzar(new Solicitud(null, null)).orElseThrow();
        assertTrue(servicio.lanzar(new Solicitud(null, null)).isEmpty());

        retenerTopologia.countDown();
        esperarFin(servicio);
    }

    @Test
    void siLaTopologiaNoEstaCargadaQuedaFallida() throws InterruptedException {
        when(contexto.exigir()).thenThrow(new IllegalStateException("la topologia aun no se ha cargado"));
        ServicioBalanceDistribuido servicio = servicio();

        servicio.lanzar(new Solicitud(null, null)).orElseThrow();
        ServicioBalanceDistribuido.Ejecucion fin = esperarFin(servicio);

        assertEquals(EstadoEjecucion.FALLIDA, fin.estado());
        assertEquals("la topologia aun no se ha cargado", fin.error());
        verify(balance, never()).guardarTransformadores(any());
    }

    @Test
    void sinNingunaEjecucionUltimaEjecucionQuedaVacia() {
        assertTrue(servicio().ultimaEjecucion().isEmpty());
    }
}
