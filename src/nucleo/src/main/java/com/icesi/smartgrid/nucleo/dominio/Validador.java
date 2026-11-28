package com.icesi.smartgrid.nucleo.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Validador del contrato R12 (docs/specs/01-contrato-datagrama.md, RF-01).
 * Este commit cubre meter_id, transformer_id y timestamp; voltage_rms, active_power,
 * cumulative_kwh y event_code se agregan en el commit siguiente de esta misma tarea.
 */
public final class Validador {

    private static final Pattern TRANSFORMER_ID = Pattern.compile("^T-\\d{3}$");
    private static final Duration TOLERANCIA_FUTURO = Duration.ofMinutes(5);

    private final Topologia topologia;
    private final Supplier<Instant> reloj;

    public Validador(Topologia topologia) {
        this(topologia, Instant::now);
    }

    /** Constructor para pruebas: permite fijar el reloj y hacer determinista la regla de timestamp futuro. */
    public Validador(Topologia topologia, Supplier<Instant> reloj) {
        if (topologia == null || reloj == null) {
            throw new IllegalArgumentException("topologia y reloj son obligatorios");
        }
        this.topologia = topologia;
        this.reloj = reloj;
    }

    /** RF-01: lista de errores encontrados; vacia significa datagrama valido. */
    public List<String> validar(Datagrama datagrama) {
        List<String> errores = new ArrayList<>();
        validarMeterId(datagrama, errores);
        validarTransformerId(datagrama, errores);
        validarTimestamp(datagrama, errores);
        return errores;
    }

    private void validarMeterId(Datagrama datagrama, List<String> errores) {
        if (TipoDispositivo.deducir(datagrama.meterId()) == null) {
            errores.add("meter_id no respeta ningun patron del contrato: " + datagrama.meterId());
        }
    }

    private void validarTransformerId(Datagrama datagrama, List<String> errores) {
        String transformerId = datagrama.transformerId();
        if (!TRANSFORMER_ID.matcher(transformerId).matches()) {
            errores.add("transformer_id con formato invalido: " + transformerId);
            return;
        }
        if (!topologia.existeTransformador(transformerId)) {
            errores.add("transformer_id no existe en la topologia: " + transformerId);
        }
    }

    private void validarTimestamp(Datagrama datagrama, List<String> errores) {
        Instant timestamp = datagrama.timestamp();
        if (timestamp == null) {
            errores.add("timestamp obligatorio");
            return;
        }
        if (timestamp.isAfter(reloj.get().plus(TOLERANCIA_FUTURO))) {
            errores.add("timestamp en el futuro (mas de 5 min): " + timestamp);
        }
    }
}
