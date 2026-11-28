package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatagramaTest {

    private static final Instant AHORA = Instant.parse("2025-01-01T00:00:00Z");

    @Test
    void deContratoDejaCircuitoYZonaNulos() {
        Datagrama datagrama = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        assertNull(datagrama.circuitoId());
        assertNull(datagrama.zona());
    }

    @Test
    void enriquecidoAgregaCircuitoYZonaSinCambiarElResto() {
        Datagrama original = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        Datagrama enriquecido = original.enriquecido("C-01", "NORTE");

        assertEquals("C-01", enriquecido.circuitoId());
        assertEquals("NORTE", enriquecido.zona());
        assertEquals(original.meterId(), enriquecido.meterId());
        assertEquals(original.transformerId(), enriquecido.transformerId());
        assertEquals(original.timestamp(), enriquecido.timestamp());
    }

    @Test
    void tipoDispositivoDelegaEnTipoDispositivoDeducir() {
        Datagrama macro = Datagrama.deContrato("MACRO-T-001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        assertEquals(TipoDispositivo.MACROMEDIDOR, macro.tipoDispositivo());
    }

    @Test
    void meterIdNuloLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> Datagrama.deContrato(null, "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL));
    }

    @Test
    void transformerIdNuloLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> Datagrama.deContrato("SM-0001", null, AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL));
    }

    @Test
    void eventCodeNuloLanzaExcepcion() {
        assertThrows(IllegalArgumentException.class,
                () -> Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, null));
    }

    /** AC-01-2: reenviar el mismo datagrama 2 veces debe dejar 1 sola fila (misma clave de idempotencia). */
    @Test
    void claveIdempotenciaEsIgualParaElMismoMeterIdYTimestamp() {
        Datagrama primero = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        Datagrama reenviado = Datagrama.deContrato("SM-0001", "T-101", AHORA, 120.0, 0.9, 4412.0, CatalogoEventos.NORMAL);

        assertEquals(primero.claveIdempotencia(), reenviado.claveIdempotencia());
    }

    @Test
    void claveIdempotenciaCambiaConElMeterIdOConElTimestamp() {
        Datagrama base = Datagrama.deContrato("SM-0001", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        Datagrama otroMedidor = Datagrama.deContrato("SM-0002", "T-101", AHORA, 119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);
        Datagrama otroInstante = Datagrama.deContrato("SM-0001", "T-101", AHORA.plusSeconds(30),
                119.6, 0.863, 4411.13, CatalogoEventos.NORMAL);

        assertTrue(!base.claveIdempotencia().equals(otroMedidor.claveIdempotencia()));
        assertTrue(!base.claveIdempotencia().equals(otroInstante.claveIdempotencia()));
    }
}
