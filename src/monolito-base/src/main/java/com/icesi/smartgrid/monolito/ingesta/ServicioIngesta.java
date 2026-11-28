package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.nucleo.dominio.Alarma;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.Evento;
import com.icesi.smartgrid.nucleo.dominio.OrigenEvento;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.Estado;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.TipoEntidad;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEventos;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Modelo de la ingesta del monolito (MVC "Fat Model": aqui estan las reglas; el controlador
 * solo recibe y delega). Flujo SINCRONO de docs/specs/04-monolito.md, todo dentro de la misma
 * peticion HTTP:
 *
 * <pre>
 * recibir -> Extraer campos + validar (Validador) -> Combinar datos de red (circuito, zona)
 *         -> [una transaccion] lectura + evento + estado de la red + alarma si es critico
 *         -> responder 202 -> avisar la alarma nueva (despues de confirmar)
 * </pre>
 *
 * <p>Sin colas, sin hilos propios, sin optimizaciones (RNF-10): es la linea base de la
 * comparacion; lo que tarde PostgreSQL lo espera el dispositivo.</p>
 */
@Service
public class ServicioIngesta {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioIngesta.class);

    /** Lo que se le responde al dispositivo con el 202 (JSON: nuevo, critico, alarma_id). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ResultadoIngesta(boolean nuevo, boolean critico, Long alarmaId) {
    }

    private final ContextoRed contexto;
    private final EjecutorSql sql;
    private final RepositorioLecturas lecturas;
    private final RepositorioEventos eventos;
    private final RepositorioEstadoRed estados;
    private final RepositorioAlarmas alarmas;
    private final ApplicationEventPublisher publicador;

    public ServicioIngesta(ContextoRed contexto, EjecutorSql sql, RepositorioLecturas lecturas,
                           RepositorioEventos eventos, RepositorioEstadoRed estados,
                           RepositorioAlarmas alarmas, ApplicationEventPublisher publicador) {
        this.contexto = contexto;
        this.sql = sql;
        this.lecturas = lecturas;
        this.eventos = eventos;
        this.estados = estados;
        this.alarmas = alarmas;
        this.publicador = publicador;
    }

    // ------------------------------------------------------------------ CUC "Transmitir telemetria"

    /**
     * RF-10: valida, persiste y (si es critico) genera la alarma antes de responder.
     *
     * @throws DatagramaInvalidoException con todos los motivos (RF-01); no se persiste nada
     */
    public ResultadoIngesta recibirDatagrama(DatagramaJson json) {
        ContextoRed.Estado red = contexto.exigir();
        Datagrama datagrama = extraerCampos(json);
        validar(red, datagrama);
        Datagrama enriquecido = combinarDatosDeRed(red, datagrama);
        boolean critico = red.validador().esCritico(enriquecido);

        ResultadoTransaccion resultado = sql.enTransaccion(() -> {
            // RF-02: si la lectura ya estaba, este datagrama ya se proceso entero; nada mas que hacer.
            if (!lecturas.insertar(enriquecido)) {
                return new ResultadoTransaccion(false, Optional.empty());
            }
            actualizarEstado(enriquecido, critico);
            if (esNormal(enriquecido.eventCode())) {
                return new ResultadoTransaccion(true, Optional.empty());
            }
            eventos.registrar(new Evento(enriquecido.meterId(), enriquecido.transformerId(), enriquecido.timestamp(),
                    enriquecido.eventCode(), origenDeTelemetria(enriquecido), null));
            return new ResultadoTransaccion(true, critico ? registrarAlarma(enriquecido) : Optional.empty());
        });

        resultado.alarma().ifPresent(this::avisar);
        return new ResultadoIngesta(resultado.nuevo(), critico, resultado.alarma().map(AlarmaRegistrada::id).orElse(null));
    }

    // ------------------------------------------------------------------ CUC "Registrar evento" (campo/cuadrilla)

    /** {@code POST /api/eventos}: evento sin medicion, de una terminal de campo o una cuadrilla. */
    public ResultadoIngesta recibirEventoDeCampo(EventoCampoJson json) {
        ContextoRed.Estado red = contexto.exigir();
        List<String> motivos = new ArrayList<>();
        OrigenEvento origen = origenDeCampo(json.origen(), motivos);
        Datagrama comoDatagrama = extraerCampos(new DatagramaJson(json.meterId(), json.transformerId(),
                json.timestamp(), 0.0, 0.0, 0.0, json.eventCode()), motivos);
        if (comoDatagrama != null) {
            motivos.addAll(red.validador().validar(comoDatagrama));
        }
        if (esNormal(json.eventCode())) {
            motivos.add("un evento de campo no puede ser NORMAL");
        }
        if (!motivos.isEmpty()) {
            throw new DatagramaInvalidoException(motivos);
        }
        Datagrama enriquecido = combinarDatosDeRed(red, comoDatagrama);
        boolean critico = red.validador().esCritico(enriquecido);

        Optional<AlarmaRegistrada> alarma = sql.enTransaccion(() -> {
            boolean nuevo = eventos.registrar(new Evento(enriquecido.meterId(), enriquecido.transformerId(),
                    enriquecido.timestamp(), enriquecido.eventCode(), origen, json.descripcion()));
            if (!nuevo) {
                return Optional.<AlarmaRegistrada>empty();
            }
            actualizarEstado(enriquecido, critico);
            return critico ? registrarAlarma(enriquecido) : Optional.<AlarmaRegistrada>empty();
        });

        alarma.ifPresent(this::avisar);
        return new ResultadoIngesta(true, critico, alarma.map(AlarmaRegistrada::id).orElse(null));
    }

    // ------------------------------------------------------------------ pasos del flujo

    /**
     * Avisa la alarma nueva (Observer, RF-11). Ocurre DESPUES de confirmar la transaccion: si
     * el aviso falla, la alarma ya esta guardada y el dispositivo debe recibir su 202 igual
     * (un 503 lo haria reintentar algo que ya se proceso). Los operadores la ven por
     * GET /api/alarmas aunque no les llegue por SSE.
     */
    private void avisar(AlarmaRegistrada alarma) {
        try {
            publicador.publishEvent(new AlarmaRegistradaEvento(alarma));
        } catch (RuntimeException e) {
            LOG.warn("la alarma {} quedo guardada pero no se pudo avisar por SSE: {}", alarma.id(), e.getMessage());
        }
    }

    private record ResultadoTransaccion(boolean nuevo, Optional<AlarmaRegistrada> alarma) {
    }

    /** NORMAL es la lectura ordinaria (spec 01); cualquier otro codigo es un evento. */
    private static boolean esNormal(String eventCode) {
        return "NORMAL".equals(eventCode);
    }

    /** CUC "Extraer campos": JSON -> Datagrama; lanza con todos los motivos si falta algo. */
    private Datagrama extraerCampos(DatagramaJson json) {
        List<String> motivos = new ArrayList<>();
        Datagrama datagrama = extraerCampos(json, motivos);
        if (!motivos.isEmpty()) {
            throw new DatagramaInvalidoException(motivos);
        }
        return datagrama;
    }

    private Datagrama extraerCampos(DatagramaJson json, List<String> motivos) {
        int motivosPrevios = motivos.size();
        exigir(json.meterId(), "meter_id", motivos);
        exigir(json.transformerId(), "transformer_id", motivos);
        exigir(json.eventCode(), "event_code", motivos);
        exigir(json.timestamp(), "timestamp", motivos);
        exigir(json.voltageRms(), "voltage_rms", motivos);
        exigir(json.activePower(), "active_power", motivos);
        exigir(json.cumulativeKwh(), "cumulative_kwh", motivos);
        Instant timestamp = json.timestamp() == null ? null : leerInstante(json.timestamp(), motivos);
        if (motivos.size() > motivosPrevios) {
            return null;
        }
        return Datagrama.deContrato(json.meterId().trim(), json.transformerId().trim(), timestamp,
                json.voltageRms(), json.activePower(), json.cumulativeKwh(), json.eventCode().trim());
    }

    private static void validar(ContextoRed.Estado red, Datagrama datagrama) {
        List<String> motivos = red.validador().validar(datagrama);
        if (!motivos.isEmpty()) {
            throw new DatagramaInvalidoException(motivos);
        }
    }

    /** RF-01b: circuito y zona desde la topologia en memoria, sin consultar la base. */
    private static Datagrama combinarDatosDeRed(ContextoRed.Estado red, Datagrama d) {
        return d.enriquecido(
                red.topologia().circuitoDelTransformador(d.transformerId()).orElse(null),
                red.topologia().zonaDelTransformador(d.transformerId()).orElse(null));
    }

    /**
     * CUC "Actualizar estado". El medidor refleja siempre su ultimo datagrama. El
     * transformador y el circuito solo suben de estado con un evento (ALERTA o CRITICO): una
     * lectura NORMAL de un medidor no borra la alarma de otro medidor del mismo transformador.
     */
    private void actualizarEstado(Datagrama d, boolean critico) {
        Estado estado = critico ? Estado.CRITICO
                : esNormal(d.eventCode()) ? Estado.NORMAL : Estado.ALERTA;
        estados.actualizar(TipoEntidad.MEDIDOR, d.meterId(), estado, d.timestamp());
        if (estado != Estado.NORMAL) {
            estados.actualizar(TipoEntidad.TRANSFORMADOR, d.transformerId(), estado, d.timestamp());
            if (d.circuitoId() != null) {
                estados.actualizar(TipoEntidad.CIRCUITO, d.circuitoId(), estado, d.timestamp());
            }
        }
    }

    private Optional<AlarmaRegistrada> registrarAlarma(Datagrama d) {
        return alarmas.registrar(Alarma.nueva(d.meterId(), d.transformerId(), d.timestamp(), d.eventCode()));
    }

    private static OrigenEvento origenDeTelemetria(Datagrama d) {
        return d.tipoDispositivo() == TipoDispositivo.TERMINAL_CAMPO ? OrigenEvento.TERMINAL : OrigenEvento.TELEMETRIA;
    }

    private static OrigenEvento origenDeCampo(String origen, List<String> motivos) {
        if ("TERMINAL".equals(origen)) {
            return OrigenEvento.TERMINAL;
        }
        if ("CUADRILLA".equals(origen)) {
            return OrigenEvento.CUADRILLA;
        }
        motivos.add("origen debe ser TERMINAL o CUADRILLA: " + origen);
        return null;
    }

    private static void exigir(Object valor, String campo, List<String> motivos) {
        if (valor == null || (valor instanceof String s && s.isBlank())) {
            motivos.add(campo + " es obligatorio");
        }
    }

    /**
     * Acepta ISO-8601 con zona ({@code 2025-01-01T00:00:30Z}, {@code ...-05:00}) y sin zona
     * como en el contrato y el dataset ({@code 2025-01-01T00:00:30} o con espacio): sin zona
     * se toma como UTC, igual que la carga de historicos (RNF-05).
     */
    static Instant leerInstante(String texto, List<String> motivos) {
        String limpio = texto.trim().replace(' ', 'T');
        try {
            return OffsetDateTime.parse(limpio).toInstant();
        } catch (DateTimeParseException conZona) {
            try {
                return LocalDateTime.parse(limpio).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException sinZona) {
                motivos.add("timestamp no es ISO-8601: " + texto);
                return null;
            }
        }
    }
}
