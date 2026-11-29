package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LectorDatasetIntercaladoTest {

    private static final String ENCABEZADO =
            "meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento";

    /** Igual que telemetria_ami_piloto.csv: el año de cada dispositivo seguido, uno tras otro. */
    private static Path agrupadoPorDispositivo(Path dir, int dispositivos, int filasPorDispositivo) throws IOException {
        StringBuilder sb = new StringBuilder(ENCABEZADO).append('\n');
        for (int m = 1; m <= dispositivos; m++) {
            for (int f = 0; f < filasPorDispositivo; f++) {
                String ts = Instant.parse("2025-01-01T00:00:00Z").plusSeconds(30L * f).toString()
                        .replace('T', ' ').replace("Z", "");
                sb.append(String.format("SM-%04d,T-101,%s,120.0,0.8,%d.5,NORMAL%n", m, ts, 4000 + f));
            }
        }
        Path csv = dir.resolve("telemetria.csv");
        Files.writeString(csv, sb.toString());
        return csv;
    }

    @Test
    void entregaTodasLasFilasMezcladasEnOrdenDeHora(@TempDir Path dir) throws IOException {
        Path csv = agrupadoPorDispositivo(dir, 50, 40);
        List<Datagrama> salida = new ArrayList<>();
        try (LectorDatasetIntercalado lector = new LectorDatasetIntercalado(csv)) {
            assertEquals(50, lector.bloques(), "un bloque por dispositivo");
            lector.forEachRemaining(salida::add);
        }

        assertEquals(50 * 40, salida.size(), "no se pierde ni se repite ninguna fila");
        assertEquals(50 * 40, new HashSet<>(salida.stream().map(d -> d.meterId() + d.timestamp()).toList()).size());
        for (int i = 1; i < salida.size(); i++) {
            assertFalse(salida.get(i).timestamp().isBefore(salida.get(i - 1).timestamp()), "orden por hora");
        }
        // Los primeros 50 son el primer instante de los 50 dispositivos, no 50 filas de SM-0001.
        Set<String> primeros = new HashSet<>();
        salida.subList(0, 50).forEach(d -> primeros.add(d.meterId()));
        assertEquals(50, primeros.size());
        assertEquals(4000.5, salida.get(0).cumulativeKwh());
    }

    @Test
    void unArchivoNoAgrupadoTampocoPierdeFilas(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("mezclado.csv");
        Files.writeString(csv, String.join("\n", ENCABEZADO,
                "SM-0001,T-101,2025-01-01 00:00:00,120,0.8,1,NORMAL",
                "SM-0002,T-101,2025-01-01 00:00:00,120,0.8,1,NORMAL",
                "SM-0001,T-101,2025-01-01 00:00:30,120,0.8,2,NORMAL",
                "SM-0002,T-101,2025-01-01 00:00:30,120,0.8,2,LAST_GASP", ""));
        List<Datagrama> salida = new ArrayList<>();
        try (LectorDatasetIntercalado lector = new LectorDatasetIntercalado(csv)) {
            lector.forEachRemaining(salida::add);
        }
        assertEquals(4, salida.size());
        assertTrue(salida.stream().anyMatch(d -> d.eventCode().equals("LAST_GASP")));
    }

    @Test
    void leeArchivosConFinDeLineaWindows(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("crlf.csv");
        Files.writeString(csv, ENCABEZADO + "\r\nSM-0001,T-101,2025-01-01 00:00:00,120,0.8,1,NORMAL\r\n");
        try (LectorDatasetIntercalado lector = new LectorDatasetIntercalado(csv)) {
            assertEquals("NORMAL", lector.next().eventCode());
            assertFalse(lector.hasNext());
        }
    }
}
