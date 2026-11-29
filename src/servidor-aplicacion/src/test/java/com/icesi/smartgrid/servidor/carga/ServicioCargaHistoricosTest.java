package com.icesi.smartgrid.servidor.carga;

import com.icesi.smartgrid.nucleo.persistencia.RepositorioCargaHistorica;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Carga;
import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Estado;
import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Solicitud;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ServicioCargaHistoricos}: validacion fila por fila (RF-09b), el candado de una sola
 * carga a la vez (igual que el balance) y que un archivo que no existe deja la carga FALLIDA.
 */
class ServicioCargaHistoricosTest {

    @TempDir
    Path carpeta;

    private RepositorioLecturas lecturas;
    private RepositorioCargaHistorica bitacora;

    @BeforeEach
    void dobles() {
        lecturas = mock(RepositorioLecturas.class);
        bitacora = mock(RepositorioCargaHistorica.class);
        when(bitacora.iniciar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(1L);
    }

    private ServicioCargaHistoricos servicio() {
        return new ServicioCargaHistoricos(lecturas, bitacora, carpeta.toString());
    }

    private Path escribirCsv(String... lineas) throws IOException {
        Path archivo = carpeta.resolve("historicos.csv");
        Files.write(archivo, List.of(lineas));
        return archivo;
    }

    private Carga esperarFin(ServicioCargaHistoricos servicio) throws InterruptedException {
        long limite = System.currentTimeMillis() + 5_000;
        while (true) {
            Carga actual = servicio.ultimaCarga().orElseThrow();
            if (actual.estado() != Estado.EN_CURSO) {
                return actual;
            }
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("la carga no termino a tiempo");
            }
            Thread.sleep(20);
        }
    }

    @Test
    void lasFilasValidasSeInsertanYLasInvalidasSeDescartan() throws Exception {
        Path archivo = escribirCsv(
                "meter_id,transformer_id,timestamp,voltage_rms,active_power,cumulative_kwh,event_code",
                "SM-0001,T-101,2025-01-01T00:00:00Z,120.0,0.8,100.0,NORMAL",
                "SM-0001,T-101,2025-01-01T00:00:30Z,120.0,0.8,100.5,NORMAL",
                "linea con muy pocas columnas");
        when(lecturas.insertarLote(org.mockito.ArgumentMatchers.anyCollection())).thenReturn(2);
        ServicioCargaHistoricos servicio = servicio();

        servicio.lanzar(new Solicitud(archivo.toString(), 1)).orElseThrow();
        Carga fin = esperarFin(servicio);

        assertEquals(Estado.COMPLETADA, fin.estado());
        assertEquals(2, fin.filasOk());
        assertEquals(1, fin.filasDescartadas());
        verify(bitacora).completar(1L, 2, 1);
    }

    @Test
    void unArchivoQueNoExisteQuedaFallida() throws InterruptedException {
        ServicioCargaHistoricos servicio = servicio();

        servicio.lanzar(new Solicitud(carpeta.resolve("no-existe.csv").toString(), null)).orElseThrow();
        Carga fin = esperarFin(servicio);

        assertEquals(Estado.FALLIDA, fin.estado());
        verify(bitacora).fallar(1L, 0, 0);
        verify(lecturas, never()).insertarLote(org.mockito.ArgumentMatchers.anyCollection());
    }

    @Test
    void unArchivoFueraDeLaCarpetaDeDatosSeRechaza() {
        ServicioCargaHistoricos servicio = servicio();

        assertThrows(IllegalArgumentException.class,
                () -> servicio.lanzar(new Solicitud("/etc/passwd", null)));
        assertThrows(IllegalArgumentException.class,
                () -> servicio.lanzar(new Solicitud(carpeta.resolve("../fuera.csv").toString(), null)));
        verify(bitacora, never()).iniciar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void siYaHayUnaEnCursoLanzarDevuelveVacio() throws Exception {
        Path archivo = escribirCsv(
                "meter_id,transformer_id,timestamp,voltage_rms,active_power,cumulative_kwh,event_code",
                "SM-0001,T-101,2025-01-01T00:00:00Z,120.0,0.8,100.0,NORMAL");
        CountDownLatch retener = new CountDownLatch(1);
        when(lecturas.insertarLote(org.mockito.ArgumentMatchers.anyCollection())).thenAnswer(invocacion -> {
            retener.await();
            return 1;
        });
        ServicioCargaHistoricos servicio = servicio();

        servicio.lanzar(new Solicitud(archivo.toString(), 1)).orElseThrow();
        assertTrue(servicio.lanzar(new Solicitud(archivo.toString(), 1)).isEmpty());

        retener.countDown();
        esperarFin(servicio);
    }

    @Test
    void sinNingunaCargaUltimaCargaQuedaVacia() {
        assertTrue(servicio().ultimaCarga().isEmpty());
        verify(bitacora, never()).completar(anyLong(), anyLong(), anyLong());
    }
}
