package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.dominio.Alarma;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.Evento;
import com.icesi.smartgrid.nucleo.dominio.OrigenEvento;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.Estado;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.TipoEntidad;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEventos;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Lo que el consumidor-datagramas escribe en PostgreSQL, con los repositorios de {@code nucleo}
 * (los mismos del monolito: misma logica, distinta arquitectura, D-05). Reglas de estado
 * iguales al monolito: el medidor refleja su ultimo datagrama; transformador y circuito solo
 * suben con un evento (ALERTA o CRITICO).
 */
public class PersistenciaConsumidor {

    private final EjecutorSql sql;
    private final RepositorioLecturas lecturas;
    private final RepositorioEventos eventos;
    private final RepositorioEstadoRed estados;
    private final RepositorioAlarmas alarmas;

    public PersistenciaConsumidor(EjecutorSql sql) {
        this.sql = sql;
        this.lecturas = new RepositorioLecturas(sql);
        this.eventos = new RepositorioEventos(sql);
        this.estados = new RepositorioEstadoRed(sql);
        this.alarmas = new RepositorioAlarmas(sql);
    }

    public EjecutorSql sql() {
        return sql;
    }

    /**
     * {@code consolidador-lecturas} + {@code actualizador-estado}: un lote de lecturas NO criticas
     * en una transaccion. Las que traen medicion van a {@code lectura} por lotes de 500 (RF-06);
     * los eventos (VOLTAGE_SAG, reportes de campo) a {@code evento}.
     *
     * @return cuantas lecturas eran nuevas
     */
    public int guardarLote(Collection<LecturaValidada> lote) {
        return sql.enTransaccion(() -> {
            List<Datagrama> conMedicion = lote.stream().filter(PersistenciaConsumidor::traeMedicion)
                    .map(PersistenciaConsumidor::aDominio).toList();
            int nuevas = lecturas.insertarLote(conMedicion);
            // Estado: una sola actualizacion por entidad (la mas reciente del lote) y SIEMPRE en el
            // mismo orden (medidores, transformadores, circuitos; cada grupo por id). Con un orden
            // global unico, dos escritores concurrentes no pueden bloquearse mutuamente (deadlock).
            java.util.TreeMap<String, Object[]> porEntidad = new java.util.TreeMap<>();
            for (LecturaValidada l : lote) {
                Datagrama d = aDominio(l);
                boolean evento = !"NORMAL".equals(d.eventCode());
                if (evento) {
                    eventos.registrar(evento(l, d));
                }
                Estado estado = evento ? Estado.ALERTA : Estado.NORMAL;
                anotar(porEntidad, TipoEntidad.MEDIDOR, d.meterId(), estado, d.timestamp());
                if (evento) {
                    anotar(porEntidad, TipoEntidad.TRANSFORMADOR, d.transformerId(), estado, d.timestamp());
                    if (!l.circuitoId.isEmpty()) {
                        anotar(porEntidad, TipoEntidad.CIRCUITO, l.circuitoId, estado, d.timestamp());
                    }
                }
            }
            porEntidad.values().forEach(e ->
                    estados.actualizar((TipoEntidad) e[0], (String) e[1], (Estado) e[2], (Instant) e[3]));
            return nuevas;
        });
    }

    /** Clave ordenable "tipo|id": el orden del TreeMap es el orden global de bloqueo. */
    private static void anotar(java.util.TreeMap<String, Object[]> porEntidad, TipoEntidad tipo, String id,
                               Estado estado, Instant ts) {
        String clave = tipo.ordinal() + "|" + id;
        Object[] previo = porEntidad.get(clave);
        if (previo == null || !((Instant) previo[3]).isAfter(ts)) {
            porEntidad.put(clave, new Object[]{tipo, id, estado, ts});
        }
    }

    /**
     * {@code detector-alarmas}: un critico ya deduplicado por el inbox. Lectura (si trae medicion),
     * evento, estado CRITICO y alarma, en la transaccion que abrio quien llama.
     */
    public Optional<AlarmaRegistrada> guardarCritico(LecturaValidada l) {
        Datagrama d = aDominio(l);
        if (traeMedicion(l)) {
            lecturas.insertar(d);
        }
        eventos.registrar(evento(l, d));
        actualizarEstado(l, d, Estado.CRITICO);
        return alarmas.registrar(Alarma.nueva(d.meterId(), d.transformerId(), d.timestamp(), d.eventCode()));
    }

    private void actualizarEstado(LecturaValidada l, Datagrama d, Estado estado) {
        estados.actualizar(TipoEntidad.MEDIDOR, d.meterId(), estado, d.timestamp());
        if (estado != Estado.NORMAL) {
            estados.actualizar(TipoEntidad.TRANSFORMADOR, d.transformerId(), estado, d.timestamp());
            if (!l.circuitoId.isEmpty()) {
                estados.actualizar(TipoEntidad.CIRCUITO, l.circuitoId, estado, d.timestamp());
            }
        }
    }

    /** Los reportes de campo (TERMINAL por /eventos, CUADRILLA) no traen medicion: solo evento. */
    static boolean traeMedicion(LecturaValidada l) {
        return !"CUADRILLA".equals(l.origen) && !(l.descripcion != null && !l.descripcion.isEmpty());
    }

    private static Evento evento(LecturaValidada l, Datagrama d) {
        return new Evento(d.meterId(), d.transformerId(), d.timestamp(), d.eventCode(),
                OrigenEvento.valueOf(l.origen), l.descripcion == null || l.descripcion.isEmpty() ? null : l.descripcion);
    }

    static Datagrama aDominio(LecturaValidada l) {
        return Datagrama.deContrato(l.datagrama.meterId, l.datagrama.transformerId, Instant.parse(l.datagrama.timestamp),
                l.datagrama.voltageRms, l.datagrama.activePower, l.datagrama.cumulativeKwh, l.datagrama.eventCode)
                .enriquecido(l.circuitoId, l.zona);
    }
}
