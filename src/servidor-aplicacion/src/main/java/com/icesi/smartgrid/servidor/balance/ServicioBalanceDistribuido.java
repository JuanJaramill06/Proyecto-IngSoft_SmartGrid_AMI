package com.icesi.smartgrid.servidor.balance;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.distribuido.contrato.EjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.EstadoEjecucionBalance;
import com.icesi.smartgrid.distribuido.contrato.ServicioAnaliticaPrx;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.AbstractMap.SimpleEntry;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Balance de energia anual del lado distribuido (docs/specs/06-analitica.md, 08-aplicacion.md,
 * RF-13 "misma API" que el monolito): la misma {@link Solicitud}/{@link Ejecucion}, pero este
 * servicio ya no calcula nada el mismo. Es un cliente ICE de {@code maestro-analitica} (Broker,
 * D-20/D-21, localizado SOLO por su identidad via IceGrid): el maestro reparte entre los
 * worker-balance externos (procesos aparte) y persiste los resultados; aqui solo se dispara y
 * se consulta el estado por el proxy.
 */
@Service
public class ServicioBalanceDistribuido {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioBalanceDistribuido.class);

    public enum EstadoEjecucion { EN_CURSO, COMPLETADA, FALLIDA }

    /** Igual forma que la {@code Solicitud} del monolito (RF-13). Vacio = todo. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Solicitud(Set<Integer> meses, Set<String> transformadores) {

        public Solicitud {
            meses = meses == null ? Set.of() : Set.copyOf(meses);
            transformadores = transformadores == null ? Set.of() : Set.copyOf(transformadores);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Ejecucion(long numero, EstadoEjecucion estado, Solicitud solicitud, Instant inicio, Instant fin,
                            Long duracionMs, Long cpuMs, Long memoriaPicoMb, int transformadoresCalculados,
                            int circuitosCalculados, int sinDatos, int hallazgos, String error) {
    }

    private final ServicioAnaliticaPrx maestro;
    private final int anio;

    /** La Solicitud de la ultima corrida lanzada desde ESTE servidor-aplicacion (echo en el JSON). */
    private final AtomicReference<Map.Entry<Long, Solicitud>> ultimaSolicitud = new AtomicReference<>();

    public ServicioBalanceDistribuido(ServicioAnaliticaPrx maestro,
                                      @Value("${smartgrid.balance.anio:2025}") int anio) {
        this.maestro = maestro;
        this.anio = anio;
    }

    /** @return la ejecucion EN_CURSO, o vacio si ya hay una corriendo */
    public synchronized Optional<Ejecucion> lanzar(Solicitud solicitud) {
        EjecucionBalance antes = maestro.obtenerUltimaEjecucion();
        if (antes.estado == EstadoEjecucionBalance.EnCurso) {
            return Optional.empty();
        }
        int[] meses = solicitud.meses().stream().mapToInt(Integer::intValue).toArray();
        String[] filtro = solicitud.transformadores().toArray(new String[0]);
        EjecucionBalance iniciada = maestro.ejecutarAnio(anio, meses, filtro);
        ultimaSolicitud.set(new SimpleEntry<>(iniciada.numero, solicitud));
        LOG.info("balance distribuido {} lanzado via maestro-analitica (ICE)", iniciada.numero);
        return Optional.of(mapear(iniciada));
    }

    public Optional<Ejecucion> ultimaEjecucion() {
        EjecucionBalance actual = maestro.obtenerUltimaEjecucion();
        if (actual.estado == EstadoEjecucionBalance.SinEjecucion) {
            return Optional.empty();
        }
        return Optional.of(mapear(actual));
    }

    private Ejecucion mapear(EjecucionBalance e) {
        Map.Entry<Long, Solicitud> guardada = ultimaSolicitud.get();
        Solicitud solicitud = guardada != null && guardada.getKey() == e.numero ? guardada.getValue() : null;
        boolean enCurso = e.estado == EstadoEjecucionBalance.EnCurso;
        return new Ejecucion(e.numero, aEstado(e.estado), solicitud, instante(e.inicio), instante(e.fin),
                enCurso ? null : e.duracionMs, enCurso ? null : e.cpuMs, enCurso ? null : e.memoriaPicoMb,
                e.transformadoresCalculados, e.circuitosCalculados, e.sinDatos, e.hallazgos, e.error);
    }

    private static EstadoEjecucion aEstado(EstadoEjecucionBalance estado) {
        return switch (estado) {
            case EnCurso -> EstadoEjecucion.EN_CURSO;
            case Completada -> EstadoEjecucion.COMPLETADA;
            case Fallida -> EstadoEjecucion.FALLIDA;
            case SinEjecucion -> throw new IllegalStateException("SinEjecucion no se mapea a una Ejecucion");
        };
    }

    private static Instant instante(String iso) {
        return iso == null || iso.isEmpty() ? null : Instant.parse(iso);
    }
}
