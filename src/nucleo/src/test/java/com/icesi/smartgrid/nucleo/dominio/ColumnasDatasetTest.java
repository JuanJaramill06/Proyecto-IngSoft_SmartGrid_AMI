package com.icesi.smartgrid.nucleo.dominio;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ColumnasDatasetTest {

    @Test
    void aceptaElEncabezadoRealDelDatasetEnEspanol() {
        Map<String, Integer> c = ColumnasDataset.indexar(
                "meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento");
        assertEquals(0, c.get("meter_id"));
        assertEquals(3, c.get("voltage_rms"));
        assertEquals(4, c.get("active_power"));
        assertEquals(5, c.get("cumulative_kwh"));
        assertEquals(6, c.get("event_code"));
    }

    @Test
    void aceptaElEncabezadoDelContratoEnCualquierOrdenYConBom() {
        Map<String, Integer> c = ColumnasDataset.indexar(
                "﻿event_code, timestamp ,meter_id,transformer_id,voltage_rms,active_power,cumulative_kwh");
        assertEquals(0, c.get("event_code"));
        assertEquals(1, c.get("timestamp"));
        assertEquals(2, c.get("meter_id"));
    }

    @Test
    void rechazaUnEncabezadoIncompletoOVacio() {
        assertThrows(IllegalArgumentException.class,
                () -> ColumnasDataset.indexar("meter_id,transformer_id,timestamp,voltaje_rms"));
        assertThrows(IllegalArgumentException.class, () -> ColumnasDataset.indexar(""));
        assertThrows(IllegalArgumentException.class, () -> ColumnasDataset.indexar(null));
    }
}
