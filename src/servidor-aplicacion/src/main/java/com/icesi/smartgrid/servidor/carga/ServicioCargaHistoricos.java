package com.icesi.smartgrid.servidor.carga;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCargaHistorica;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * CUC "Cargar históricos" (RF-09b, AC-03-4): lee el CSV de lecturas linea por linea (mismas
 * columnas del contrato, docs/specs/01), descarta las filas invalidas (Extraer campos) y las
 * cuenta, e inserta el resto en lotes con {@link RepositorioLecturas#insertarLote} (idempotente
 * por {@code (meter_id, ts)}, RF-02). Puede ser el archivo completo o un solo mes.
 *
 * <p>Corre en un hilo de fondo, igual que el balance: una carga a la vez, {@code GET} consulta
 * el progreso sin bloquear. Cada carga tambien queda en {@code carga_historica} para la
 * bitacora (RF-09b).</p>
 */
@Service
public class ServicioCargaHistoricos {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioCargaHistoricos.class);
    private static final String[] COLUMNAS_OBLIGATORIAS =
            {"meter_id", "transformer_id", "timestamp", "voltage_rms", "active_power", "cumulative_kwh", "event_code"};

    public enum Estado { EN_CURSO, COMPLETADA, FALLIDA }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Solicitud(String archivo, Integer mes) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Carga(long numero, Estado estado, String archivo, Integer mes, Instant inicio, Instant fin,
                        long filasOk, long filasDescartadas, String error) {
    }

    private final RepositorioLecturas lecturas;
    private final RepositorioCargaHistorica bitacora;
    private final Path datosDir;
    private final ExecutorService hilo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "carga-historicos");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<Carga> ultima = new AtomicReference<>();

    public ServicioCargaHistoricos(RepositorioLecturas lecturas, RepositorioCargaHistorica bitacora,
                                    @Value("${smartgrid.cargas.datos-dir:/datos}") String datosDir) {
        this.lecturas = lecturas;
        this.bitacora = bitacora;
        this.datosDir = Path.of(datosDir).toAbsolutePath().normalize();
    }

    /** @return la carga EN_CURSO, o vacio si ya hay una corriendo */
    public synchronized Optional<Carga> lanzar(Solicitud solicitud) {
        Carga actual = ultima.get();
        if (actual != null && actual.estado() == Estado.EN_CURSO) {
            return Optional.empty();
        }
        // El archivo viene del cuerpo de la peticion (RF-09b): se limita a datosDir para que
        // nadie pida una ruta fuera del dataset (p. ej. "../../etc/passwd").
        Path solicitado = datosDir.resolve(solicitud.archivo()).normalize();
        if (!solicitado.startsWith(datosDir)) {
            throw new IllegalArgumentException("el archivo debe estar dentro de " + datosDir);
        }
        long id = bitacora.iniciar(solicitud.archivo(), solicitud.mes());
        Carga inicial = new Carga(id, Estado.EN_CURSO, solicitud.archivo(), solicitud.mes(), Instant.now(), null,
                0, 0, null);
        ultima.set(inicial);
        hilo.submit(() -> ultima.set(cargar(inicial, solicitado)));
        return Optional.of(inicial);
    }

    public Optional<Carga> ultimaCarga() {
        return Optional.ofNullable(ultima.get());
    }

    private Carga cargar(Carga inicial, Path archivo) {
        long filasOk = 0;
        long filasDescartadas = 0;
        try (BufferedReader lector = Files.newBufferedReader(archivo)) {
            Map<String, Integer> columnas = indexarColumnas(lector.readLine(), inicial.archivo());
            List<Datagrama> lote = new ArrayList<>(500);
            String linea;
            while ((linea = lector.readLine()) != null) {
                Datagrama datagrama = leerFila(linea, columnas);
                if (datagrama == null) {
                    filasDescartadas++;
                    continue;
                }
                lote.add(datagrama);
                if (lote.size() == 500) {
                    filasOk += lecturas.insertarLote(lote);
                    lote.clear();
                }
            }
            if (!lote.isEmpty()) {
                filasOk += lecturas.insertarLote(lote);
            }
            bitacora.completar(inicial.numero(), filasOk, filasDescartadas);
            LOG.info("carga de historicos {} completada: {} filas ok, {} descartadas",
                    inicial.numero(), filasOk, filasDescartadas);
            return new Carga(inicial.numero(), Estado.COMPLETADA, inicial.archivo(), inicial.mes(), inicial.inicio(),
                    Instant.now(), filasOk, filasDescartadas, null);
        } catch (IOException | RuntimeException e) {
            LOG.error("fallo la carga de historicos {}", inicial.numero(), e);
            bitacora.fallar(inicial.numero(), filasOk, filasDescartadas);
            return new Carga(inicial.numero(), Estado.FALLIDA, inicial.archivo(), inicial.mes(), inicial.inicio(),
                    Instant.now(), filasOk, filasDescartadas, e.getMessage());
        }
    }

    private static Map<String, Integer> indexarColumnas(String encabezado, String archivo) {
        if (encabezado == null) {
            throw new IllegalArgumentException("el archivo de historicos esta vacio: " + archivo);
        }
        String[] nombres = encabezado.split(",");
        Map<String, Integer> indices = new HashMap<>();
        for (int i = 0; i < nombres.length; i++) {
            indices.put(nombres[i].trim(), i);
        }
        for (String columna : COLUMNAS_OBLIGATORIAS) {
            if (!indices.containsKey(columna)) {
                throw new IllegalArgumentException("falta la columna " + columna + " en " + archivo);
            }
        }
        return indices;
    }

    /** @return el datagrama de la fila, o {@code null} si alguna columna no se pudo leer (se descarta) */
    private static Datagrama leerFila(String linea, Map<String, Integer> columnas) {
        try {
            String[] campos = linea.split(",", -1);
            return Datagrama.deContrato(
                    valor(campos, columnas, "meter_id"),
                    valor(campos, columnas, "transformer_id"),
                    leerInstante(valor(campos, columnas, "timestamp")),
                    Double.parseDouble(valor(campos, columnas, "voltage_rms")),
                    Double.parseDouble(valor(campos, columnas, "active_power")),
                    Double.parseDouble(valor(campos, columnas, "cumulative_kwh")),
                    valor(campos, columnas, "event_code"));
        } catch (RuntimeException filaInvalida) {
            return null;
        }
    }

    private static String valor(String[] campos, Map<String, Integer> columnas, String nombre) {
        return campos[columnas.get(nombre)].trim();
    }

    /** Mismos formatos que acepta el contrato (con o sin zona; sin zona se asume UTC, RNF-05). */
    private static Instant leerInstante(String texto) {
        String limpio = texto.replace(' ', 'T');
        try {
            return OffsetDateTime.parse(limpio).toInstant();
        } catch (DateTimeParseException conZona) {
            return LocalDateTime.parse(limpio).toInstant(ZoneOffset.UTC);
        }
    }
}
