package com.icesi.smartgrid.nucleo.dominio;

import java.util.regex.Pattern;

/**
 * Tipo de dispositivo AMI, deducido del prefijo de {@code meter_id} (docs/specs/01-contrato-datagrama.md).
 * El contrato R12 no distingue el tipo como campo propio: se infiere del identificador.
 */
public enum TipoDispositivo {
    SMART_METER(Pattern.compile("^SM-\\d{4}$")),
    MACROMEDIDOR(Pattern.compile("^MACRO-T-\\d{3}$")),
    TERMINAL_CAMPO(Pattern.compile("^TERM-\\d{3}$"));

    private final Pattern patron;

    TipoDispositivo(Pattern patron) {
        this.patron = patron;
    }

    public boolean coincideCon(String meterId) {
        return meterId != null && patron.matcher(meterId).matches();
    }

    /** @return el tipo deducido, o {@code null} si {@code meterId} no respeta ningun patron del contrato. */
    public static TipoDispositivo deducir(String meterId) {
        for (TipoDispositivo tipo : values()) {
            if (tipo.coincideCon(meterId)) {
                return tipo;
            }
        }
        return null;
    }
}
