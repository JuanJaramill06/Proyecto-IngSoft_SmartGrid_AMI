package com.icesi.smartgrid.servidor.alarmas;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.nucleo.dominio.EstadoAlarma;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Service
public class ServicioAlarmas {

    public static final int LIMITE_POR_DEFECTO = 100;
    public static final int LIMITE_MAXIMO = 1000;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AlarmaJson(long id, String circuitoId, String transformerId, String meterId, String eventCode,
                             Instant timestamp, String estado, String atendidaPor, Instant creadaEn,
                             Instant atendidaEn, Instant normalizadaEn) {

        static AlarmaJson de(AlarmaRegistrada a) {
            return new AlarmaJson(a.id(), a.circuitoId(), a.alarma().transformerId(), a.alarma().meterId(),
                    a.alarma().eventCode(), a.alarma().timestamp(), a.alarma().estado().name(),
                    a.alarma().atendidaPor(), a.creadaEn(), a.atendidaEn(), a.normalizadaEn());
        }
    }

    public sealed interface Atencion {
        record Atendida(AlarmaJson alarma) implements Atencion { }
        record NoExiste() implements Atencion { }
        record YaAtendida(AlarmaJson alarma) implements Atencion { }
    }

    public sealed interface Normalizacion {
        record Normalizada(AlarmaJson alarma) implements Normalizacion { }
        record NoExiste() implements Normalizacion { }
        record NoPermitida(AlarmaJson alarma) implements Normalizacion { }
    }

    private final RepositorioAlarmas alarmas;

    public ServicioAlarmas(RepositorioAlarmas alarmas) {
        this.alarmas = alarmas;
    }

    public List<AlarmaJson> consultar(EstadoAlarma estado, Collection<String> circuitos, int limite) {
        int acotado = Math.min(Math.max(limite, 1), LIMITE_MAXIMO);
        List<AlarmaRegistrada> encontradas = circuitos.isEmpty()
                ? alarmas.porEstado(estado, acotado)
                : alarmas.porEstadoEnCircuitos(estado, circuitos, acotado);
        return encontradas.stream().map(AlarmaJson::de).toList();
    }

    public Atencion atender(long id, String usuario) {
        return alarmas.atender(id, usuario)
                .<Atencion>map(a -> new Atencion.Atendida(AlarmaJson.de(a)))
                .orElseGet(() -> alarmas.porId(id)
                        .<Atencion>map(a -> new Atencion.YaAtendida(AlarmaJson.de(a)))
                        .orElse(new Atencion.NoExiste()));
    }

    public Normalizacion normalizar(long id, String usuario) {
        return alarmas.normalizar(id, usuario)
                .<Normalizacion>map(a -> new Normalizacion.Normalizada(AlarmaJson.de(a)))
                .orElseGet(() -> alarmas.porId(id)
                        .<Normalizacion>map(a -> new Normalizacion.NoPermitida(AlarmaJson.de(a)))
                        .orElse(new Normalizacion.NoExiste()));
    }
}
