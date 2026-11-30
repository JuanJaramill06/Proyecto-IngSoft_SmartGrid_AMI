package com.icesi.smartgrid.nucleo.dominio;

import java.util.regex.Pattern;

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

    public static TipoDispositivo deducir(String meterId) {
        for (TipoDispositivo tipo : values()) {
            if (tipo.coincideCon(meterId)) {
                return tipo;
            }
        }
        return null;
    }
}
