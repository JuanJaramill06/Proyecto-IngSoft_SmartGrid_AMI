package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * RF-17: lee el CSV del dataset como fuente de datagramas, linea por linea (sin cargarlo
 * completo en memoria, para que el simulador pueda correr sobre el dataset de ~47,3 GB con
 * la RAM del PC del laboratorio). Columnas esperadas en el encabezado (en cualquier orden):
 * {@code meter_id,transformer_id,timestamp,voltage_rms,active_power,cumulative_kwh,event_code}
 * (docs/specs/01-contrato-datagrama.md).
 */
public class LectorDatasetCsv implements Iterator<Datagrama>, AutoCloseable {

    private final BufferedReader lector;
    private final Map<String, Integer> columnas;
    private String siguienteLinea;

    public LectorDatasetCsv(Path rutaCsv) {
        try {
            this.lector = Files.newBufferedReader(rutaCsv);
            String encabezado = lector.readLine();
            if (encabezado == null) {
                throw new IllegalArgumentException("el CSV del dataset esta vacio: " + rutaCsv);
            }
            this.columnas = indexarColumnas(encabezado);
            avanzar();
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo abrir el CSV del dataset: " + rutaCsv, e);
        }
    }

    private static Map<String, Integer> indexarColumnas(String encabezado) {
        String[] nombres = encabezado.split(",");
        Map<String, Integer> indices = new HashMap<>();
        for (int i = 0; i < nombres.length; i++) {
            indices.put(nombres[i].trim(), i);
        }
        return indices;
    }

    private void avanzar() throws IOException {
        siguienteLinea = lector.readLine();
    }

    @Override
    public boolean hasNext() {
        return siguienteLinea != null;
    }

    @Override
    public Datagrama next() {
        if (siguienteLinea == null) {
            throw new NoSuchElementException("no quedan filas en el CSV del dataset");
        }
        String[] campos = siguienteLinea.split(",", -1);
        Datagrama datagrama = Datagrama.deContrato(
                valor(campos, "meter_id"),
                valor(campos, "transformer_id"),
                leerInstante(valor(campos, "timestamp")),
                Double.parseDouble(valor(campos, "voltage_rms")),
                Double.parseDouble(valor(campos, "active_power")),
                Double.parseDouble(valor(campos, "cumulative_kwh")),
                valor(campos, "event_code"));
        try {
            avanzar();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return datagrama;
    }

    private String valor(String[] campos, String columna) {
        Integer indice = columnas.get(columna);
        if (indice == null) {
            throw new IllegalArgumentException("el CSV del dataset no tiene la columna " + columna);
        }
        return campos[indice].trim();
    }

    /** Mismos formatos que acepta el contrato (con o sin zona; sin zona se asume UTC, RNF-05). */
    static Instant leerInstante(String texto) {
        String limpio = texto.replace(' ', 'T');
        try {
            return OffsetDateTime.parse(limpio).toInstant();
        } catch (DateTimeParseException conZona) {
            try {
                return LocalDateTime.parse(limpio).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException sinZona) {
                throw new IllegalArgumentException("timestamp no es ISO-8601: " + texto, sinZona);
            }
        }
    }

    @Override
    public void close() {
        try {
            lector.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
