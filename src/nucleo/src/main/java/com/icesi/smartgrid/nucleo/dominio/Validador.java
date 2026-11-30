package com.icesi.smartgrid.nucleo.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;

public final class Validador {

    private static final Pattern TRANSFORMER_ID = Pattern.compile("^T-\\d{3}$");
    private static final Duration TOLERANCIA_FUTURO = Duration.ofMinutes(5);
    private static final double VOLTAGE_RMS_MIN = 0;
    private static final double VOLTAGE_RMS_MAX = 400;

    private final Topologia topologia;
    private final CatalogoEventos catalogo;
    private final Supplier<Instant> reloj;

    public Validador(Topologia topologia, CatalogoEventos catalogo) {
        this(topologia, catalogo, Instant::now);
    }

    public Validador(Topologia topologia, CatalogoEventos catalogo, Supplier<Instant> reloj) {
        if (topologia == null || catalogo == null || reloj == null) {
            throw new IllegalArgumentException("topologia, catalogo y reloj son obligatorios");
        }
        this.topologia = topologia;
        this.catalogo = catalogo;
        this.reloj = reloj;
    }

    public List<String> validar(Datagrama datagrama) {
        List<String> errores = new ArrayList<>();
        validarMeterId(datagrama, errores);
        validarTransformerId(datagrama, errores);
        validarTimestamp(datagrama, errores);
        validarVoltageRms(datagrama, errores);
        validarActivePower(datagrama, errores);
        validarCumulativeKwh(datagrama, errores);
        validarEventCode(datagrama, errores);
        return errores;
    }

    public boolean esCritico(Datagrama datagrama) {
        return catalogo.esCritico(datagrama.eventCode());
    }

    private void validarMeterId(Datagrama datagrama, List<String> errores) {
        TipoDispositivo tipo = TipoDispositivo.deducir(datagrama.meterId());
        if (tipo == null) {
            errores.add("meter_id no respeta ningun patron del contrato: " + datagrama.meterId());
            return;
        }
        boolean esMedidorFijo = tipo == TipoDispositivo.SMART_METER || tipo == TipoDispositivo.MACROMEDIDOR;
        if (esMedidorFijo && !topologia.medidorPerteneceATransformador(datagrama.meterId(), datagrama.transformerId())) {
            errores.add("meter_id no existe o no pertenece a " + datagrama.transformerId() + ": " + datagrama.meterId());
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

    private void validarVoltageRms(Datagrama datagrama, List<String> errores) {
        double voltaje = datagrama.voltageRms();
        if (voltaje < VOLTAGE_RMS_MIN || voltaje > VOLTAGE_RMS_MAX) {
            errores.add("voltage_rms fuera de rango [0,400]: " + voltaje);
        }
    }

    private void validarActivePower(Datagrama datagrama, List<String> errores) {
        if (datagrama.activePower() < 0) {
            errores.add("active_power negativo: " + datagrama.activePower());
        }
    }

    private void validarCumulativeKwh(Datagrama datagrama, List<String> errores) {
        if (datagrama.cumulativeKwh() < 0) {
            errores.add("cumulative_kwh negativo: " + datagrama.cumulativeKwh());
        }
    }

    private void validarEventCode(Datagrama datagrama, List<String> errores) {
        String eventCode = datagrama.eventCode();
        if (!catalogo.esValido(eventCode)) {
            errores.add("event_code fuera del catalogo vigente: " + eventCode);
            return;
        }
        if (CatalogoEventos.OVERLOAD.equals(eventCode) && datagrama.tipoDispositivo() != TipoDispositivo.MACROMEDIDOR) {
            errores.add("event_code OVERLOAD solo es valido para macromedidores: " + datagrama.meterId());
        }
    }
}
