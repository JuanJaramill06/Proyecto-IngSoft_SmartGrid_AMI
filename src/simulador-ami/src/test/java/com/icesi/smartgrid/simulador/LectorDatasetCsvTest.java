package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LectorDatasetCsvTest {

    @Test
    void leeTodasLasFilasEnOrden(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("dataset.csv");
        Files.writeString(csv, String.join("\n",
                "meter_id,transformer_id,timestamp,voltage_rms,active_power,cumulative_kwh,event_code",
                "SM-0001,T-101,2025-01-01T00:00:00,119.6,0.863,4411.13,NORMAL",
                "SM-0001,T-101,2025-01-01T00:00:30,119.8,0.870,4411.20,NORMAL",
                "MACRO-T-101,T-101,2025-01-01T00:00:30,120.0,5.000,90000.00,OVERLOAD"
        ));

        List<Datagrama> leidos = new ArrayList<>();
        try (LectorDatasetCsv lector = new LectorDatasetCsv(csv)) {
            while (lector.hasNext()) {
                leidos.add(lector.next());
            }
        }

        assertEquals(3, leidos.size());
        assertEquals("SM-0001", leidos.get(0).meterId());
        assertEquals(CatalogoEventos.NORMAL, leidos.get(0).eventCode());
        assertEquals(Instant.parse("2025-01-01T00:00:00Z"), leidos.get(0).timestamp());
        assertEquals("MACRO-T-101", leidos.get(2).meterId());
        assertEquals(CatalogoEventos.OVERLOAD, leidos.get(2).eventCode());
    }

    @Test
    void funcionaConColumnasEnOtroOrden(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("dataset.csv");
        Files.writeString(csv, String.join("\n",
                "event_code,meter_id,cumulative_kwh,active_power,voltage_rms,timestamp,transformer_id",
                "NORMAL,SM-0002,100.0,1.0,120.0,2025-01-01T00:00:00,T-101"
        ));

        try (LectorDatasetCsv lector = new LectorDatasetCsv(csv)) {
            Datagrama d = lector.next();
            assertEquals("SM-0002", d.meterId());
            assertEquals("T-101", d.transformerId());
            assertFalse(lector.hasNext());
        }
    }

    @Test
    void archivoVacioLanzaExcepcion(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("vacio.csv");
        Files.writeString(csv, "");
        assertThrows(IllegalArgumentException.class, () -> new LectorDatasetCsv(csv));
    }

    @Test
    void aceptaTimestampConZonaYSinZona() {
        assertEquals(Instant.parse("2025-01-01T00:00:00Z"),
                LectorDatasetCsv.leerInstante("2025-01-01T00:00:00"));
        assertEquals(Instant.parse("2025-01-01T00:00:00Z"),
                LectorDatasetCsv.leerInstante("2025-01-01T00:00:00Z"));
    }
}
