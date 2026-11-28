package com.icesi.smartgrid.simulador;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * RF-18/AC-05-3: {@code metricas/envios-<run>.csv} con una fila por cada intento de envio
 * terminal (aceptado o no), incluidos los rechazados. Varios hilos (uno por dispositivo,
 * commit 4) llaman {@link #registrar} a la vez, asi que la escritura esta sincronizada.
 */
public class EscritorMetricas implements AutoCloseable {

    private static final String ENCABEZADO = "t_envio,meter_id,codigo_respuesta,latencia_ms,reintentos,exito";

    private final BufferedWriter escritor;

    public EscritorMetricas(Path rutaCsv) {
        try {
            if (rutaCsv.getParent() != null) {
                Files.createDirectories(rutaCsv.getParent());
            }
            this.escritor = Files.newBufferedWriter(rutaCsv);
            escritor.write(ENCABEZADO);
            escritor.newLine();
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo crear el CSV de metricas: " + rutaCsv, e);
        }
    }

    public synchronized void registrar(ResultadoEnvio r) {
        try {
            escritor.write(String.join(",",
                    r.tEnvio().toString(),
                    r.meterId(),
                    String.valueOf(r.codigoRespuesta()),
                    String.valueOf(r.latenciaMs()),
                    String.valueOf(r.reintentos()),
                    String.valueOf(r.exito())));
            escritor.newLine();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized void close() {
        try {
            escritor.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
