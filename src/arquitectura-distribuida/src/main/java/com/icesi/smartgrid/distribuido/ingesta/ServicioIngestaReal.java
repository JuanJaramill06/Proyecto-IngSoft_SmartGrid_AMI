package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.distribuido.contrato.Datagrama;
import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.distribuido.contrato.Respuesta;

import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Validador;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class ServicioIngestaReal implements Ingesta {

    public record Red(TopologiaEnMemoria topologia, Validador validador) {
    }

    private final Supplier<Red> red;
    private final Entrega entrega;

    public ServicioIngestaReal(Supplier<Red> red, Entrega entrega) {
        this.red = red;
        this.entrega = entrega;
    }

    @Override
    public Respuesta enviarDatagrama(String claveDispositivo, Datagrama datagrama) {
        String origen = TipoDispositivo.deducir(datagrama.meterId) == TipoDispositivo.TERMINAL_CAMPO
                ? "TERMINAL" : "TELEMETRIA";
        return procesar(datagrama, origen, "", false);
    }

    @Override
    public Respuesta enviarEvento(String claveDispositivo, Datagrama evento, String origen, String descripcion) {
        return procesar(evento, origen, descripcion == null ? "" : descripcion, true);
    }

    private Respuesta procesar(Datagrama entrada, String origen, String descripcion, boolean esEventoDeCampo) {
        Red vigente = red.get();
        List<String> motivos = new ArrayList<>();
        if (esEventoDeCampo) {
            if (!"TERMINAL".equals(origen) && !"CUADRILLA".equals(origen)) {
                motivos.add("origen debe ser TERMINAL o CUADRILLA: " + origen);
            }
            if ("NORMAL".equals(entrada.eventCode)) {
                motivos.add("un evento de campo no puede ser NORMAL");
            }
        }
        com.icesi.smartgrid.nucleo.dominio.Datagrama dominio = aDominio(entrada, motivos);
        if (dominio != null) {
            motivos.addAll(vigente.validador().validar(dominio));
        }
        if (!motivos.isEmpty()) {
            return new Respuesta(400, false, false, motivos.toArray(String[]::new));
        }

        String circuito = vigente.topologia().circuitoDelTransformador(dominio.transformerId()).orElse("");
        String zona = vigente.topologia().zonaDelTransformador(dominio.transformerId()).orElse("");
        LecturaValidada lectura = new LecturaValidada(normalizado(entrada, dominio), circuito, zona, origen, descripcion);
        boolean critico = vigente.validador().esCritico(dominio);

        try {
            if (critico) {
                entrega.entregarCritico(lectura);
            } else {
                entrega.publicarLectura(lectura);
            }
        } catch (Entrega.Saturado e) {
            return new Respuesta(503, false, critico, new String[]{"receptor saturado, reintente: " + e.getMessage()});
        }
        return new Respuesta(202, true, critico, new String[0]);
    }

    private static com.icesi.smartgrid.nucleo.dominio.Datagrama aDominio(Datagrama d, List<String> motivos) {
        int previos = motivos.size();
        if (vacio(d.meterId)) {
            motivos.add("meter_id es obligatorio");
        }
        if (vacio(d.transformerId)) {
            motivos.add("transformer_id es obligatorio");
        }
        if (vacio(d.eventCode)) {
            motivos.add("event_code es obligatorio");
        }
        Instant ts = vacio(d.timestamp) ? null : leerInstante(d.timestamp, motivos);
        if (vacio(d.timestamp)) {
            motivos.add("timestamp es obligatorio");
        }
        if (motivos.size() > previos) {
            return null;
        }
        return com.icesi.smartgrid.nucleo.dominio.Datagrama.deContrato(d.meterId.trim(), d.transformerId.trim(), ts,
                d.voltageRms, d.activePower, d.cumulativeKwh, d.eventCode.trim());
    }

    private static Datagrama normalizado(Datagrama original, com.icesi.smartgrid.nucleo.dominio.Datagrama d) {
        return new Datagrama(d.meterId(), d.transformerId(), d.timestamp().toString(), original.voltageRms,
                original.activePower, original.cumulativeKwh, d.eventCode());
    }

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

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }
}
