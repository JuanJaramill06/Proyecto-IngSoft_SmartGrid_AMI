package com.icesi.smartgrid.simulador;

import com.icesi.smartgrid.nucleo.dominio.ColumnasDataset;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.PriorityQueue;

/**
 * RF-17 con el dataset real: {@code telemetria_ami_piloto.csv} viene agrupado por dispositivo
 * (el año completo de SM-0001, luego el de SM-0002, ...). Leerlo de corrido mandaria un solo
 * medidor a la vez, algo que no se parece a una red real y que en el distribuido cargaria una
 * sola replica del consumidor (el reparto es por medidor). Este lector lo entrega en orden de
 * {@code timestamp}, mezclando todos los dispositivos, como llegarian al COD.
 *
 * <p>Como: (1) encuentra donde empieza el bloque de cada dispositivo con busqueda binaria sobre
 * el archivo (~36 lecturas cortas por dispositivo, sin recorrer los 47 GB); (2) abre un lector por
 * bloque sobre el MISMO canal con lecturas posicionales (sin abrir un archivo por dispositivo);
 * (3) mezcla las cabezas con una cola de prioridad por timestamp. Los bloques cubren el archivo
 * de punta a punta, asi que aunque un archivo no viniera agrupado no se pierde ninguna fila.</p>
 */
public class LectorDatasetIntercalado implements Iterator<Datagrama>, AutoCloseable {

    private static final int BUFER = 32 * 1024;

    private final FileChannel canal;
    private final long tamano;
    private final Map<String, Integer> columnas;
    private final int columnaTimestamp;
    private final PriorityQueue<Bloque> cabezas =
            new PriorityQueue<>(Comparator.comparing((Bloque b) -> b.timestamp).thenComparing(b -> b.linea));

    public LectorDatasetIntercalado(Path rutaCsv) {
        try {
            this.canal = FileChannel.open(rutaCsv, StandardOpenOption.READ);
            this.tamano = canal.size();
            Bloque encabezado = new Bloque(0, tamano);
            String primera = encabezado.siguienteLinea();
            if (primera == null) {
                throw new IllegalArgumentException("el CSV del dataset esta vacio: " + rutaCsv);
            }
            this.columnas = ColumnasDataset.indexar(primera);
            this.columnaTimestamp = columnas.get("timestamp");
            List<Long> inicios = iniciosDeBloque(encabezado.posicion);
            for (int i = 0; i < inicios.size(); i++) {
                long fin = i + 1 < inicios.size() ? inicios.get(i + 1) : tamano;
                Bloque bloque = new Bloque(inicios.get(i), fin);
                if (bloque.avanzar()) {
                    cabezas.add(bloque);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo abrir el CSV del dataset: " + rutaCsv, e);
        }
    }

    /** Cuantos bloques (dispositivos) encontro; util para el reporte y las pruebas. */
    public int bloques() {
        return cabezas.size();
    }

    @Override
    public boolean hasNext() {
        return !cabezas.isEmpty();
    }

    @Override
    public Datagrama next() {
        Bloque bloque = cabezas.poll();
        if (bloque == null) {
            throw new NoSuchElementException("no quedan filas en el CSV del dataset");
        }
        String linea = bloque.linea;
        try {
            if (bloque.avanzar()) {
                cabezas.add(bloque);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return aDatagrama(linea);
    }

    private Datagrama aDatagrama(String linea) {
        String[] campos = linea.split(",", -1);
        return Datagrama.deContrato(
                campo(campos, "meter_id"),
                campo(campos, "transformer_id"),
                LectorDatasetCsv.leerInstante(campo(campos, "timestamp")),
                Double.parseDouble(campo(campos, "voltage_rms")),
                Double.parseDouble(campo(campos, "active_power")),
                Double.parseDouble(campo(campos, "cumulative_kwh")),
                campo(campos, "event_code"));
    }

    private String campo(String[] campos, String nombre) {
        return campos[columnas.get(nombre)].trim();
    }

    // ------------------------------------------------------------------ busqueda de bloques

    /** Inicio de cada bloque de filas de un mismo meter_id, en orden de archivo. */
    private List<Long> iniciosDeBloque(long inicioDatos) throws IOException {
        List<Long> inicios = new ArrayList<>();
        long pos = inicioDatos;
        while (pos < tamano) {
            String meter = meterDeLaLineaEn(pos);
            if (meter == null) {
                break;
            }
            inicios.add(pos);
            pos = primeraLineaDeOtroMeter(pos, meter);
        }
        return inicios;
    }

    /**
     * Menor inicio de linea despues de {@code desde} cuyo meter_id no es {@code meter} (o el fin
     * del archivo). Busqueda binaria sobre bytes: valida porque cada dispositivo ocupa un bloque
     * contiguo.
     */
    private long primeraLineaDeOtroMeter(long desde, String meter) throws IOException {
        long bajo = desde + 1;
        long alto = tamano;
        while (bajo < alto) {
            long medio = bajo + (alto - bajo) / 2;
            long linea = inicioDeLineaDesde(medio);
            if (linea >= tamano || !meter.equals(meterDeLaLineaEn(linea))) {
                alto = medio;
            } else {
                bajo = medio + 1;
            }
        }
        return inicioDeLineaDesde(bajo);
    }

    /** Inicio de la primera linea que empieza en {@code x} o despues. */
    private long inicioDeLineaDesde(long x) throws IOException {
        if (x >= tamano) {
            return tamano;
        }
        ByteBuffer buf = ByteBuffer.allocate(4096);
        long pos = x - 1;
        while (pos < tamano) {
            buf.clear();
            int leidos = canal.read(buf, pos);
            if (leidos <= 0) {
                return tamano;
            }
            for (int i = 0; i < leidos; i++) {
                if (buf.get(i) == '\n') {
                    return pos + i + 1;
                }
            }
            pos += leidos;
        }
        return tamano;
    }

    private String meterDeLaLineaEn(long inicioLinea) throws IOException {
        Bloque b = new Bloque(inicioLinea, tamano);
        String linea = b.siguienteLinea();
        if (linea == null || linea.isBlank()) {
            return null;
        }
        String[] campos = linea.split(",", -1);
        return campos[columnas.get("meter_id")].trim();
    }

    // ------------------------------------------------------------------ lector de un bloque

    /** Lee lineas de [posicion, fin) del canal compartido, con su propio bufer. */
    private final class Bloque {
        long posicion;
        final long fin;
        private final ByteBuffer buf = ByteBuffer.allocate(BUFER);
        private long posBuf = -1;
        String linea;
        String timestamp;

        Bloque(long inicio, long fin) {
            this.posicion = inicio;
            this.fin = fin;
            buf.limit(0);
        }

        /** Carga la siguiente linea no vacia como cabeza; {@code false} si el bloque termino. */
        boolean avanzar() throws IOException {
            String l;
            do {
                l = siguienteLinea();
            } while (l != null && l.isBlank());
            if (l == null) {
                return false;
            }
            linea = l;
            String[] campos = l.split(",", -1);
            timestamp = campos[columnaTimestamp].trim();
            return true;
        }

        String siguienteLinea() throws IOException {
            if (posicion >= fin) {
                return null;
            }
            StringBuilder sb = new StringBuilder(96);
            while (posicion < fin) {
                if (posBuf < 0 || posicion >= posBuf + buf.limit()) {
                    buf.clear();
                    int aLeer = (int) Math.min(BUFER, fin - posicion);
                    buf.limit(aLeer);
                    int leidos = canal.read(buf, posicion);
                    if (leidos <= 0) {
                        break;
                    }
                    buf.flip();
                    posBuf = posicion;
                }
                byte c = buf.get((int) (posicion - posBuf));
                posicion++;
                if (c == '\n') {
                    break;
                }
                if (c != '\r') {
                    sb.append((char) c);
                }
            }
            return new String(sb.toString().getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        }
    }

    @Override
    public void close() {
        try {
            canal.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
