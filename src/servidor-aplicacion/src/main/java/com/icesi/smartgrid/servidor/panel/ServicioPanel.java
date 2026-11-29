package com.icesi.smartgrid.servidor.panel;

import com.icesi.smartgrid.servidor.red.ContextoRed;
import com.icesi.smartgrid.servidor.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.dominio.Circuito;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.Transformador;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.Estado;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.EstadoEntidad;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.TipoEntidad;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.Asignacion;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Panel por zona, detalle de circuito y mapa (spec 08 P1, RF-32/RF-35b), lado distribuido.
 * Misma API que el monolito (RF-13); solo cambia que la topologia viene de
 * {@code servidor.red.ContextoRed} (sin el Validador, que aqui vive en
 * {@code receptor-datagramas}). El operador solo ve los circuitos de su
 * {@code asignacion_zona} (RF-35c/AC-08-5): el estado nunca lo manda el cliente.
 */
@Service
public class ServicioPanel {

    public record CircuitoEstado(String circuitoId, String nombre, String zona, Estado estado) {
    }

    public record TransformadorEstado(String id, String nombre, String circuitoId, String zona,
                                      Double lat, Double lon, Estado estado, ClaseRiesgo clase,
                                      boolean alarmaActiva) {
    }

    public record CircuitoDetalle(String id, String nombre, String zona, Estado estado,
                                  List<TransformadorEstado> transformadores) {
    }

    private final ContextoRed contexto;
    private final RepositorioUsuarios usuarios;
    private final RepositorioEstadoRed estados;
    private final RepositorioAlarmas alarmas;
    private final RepositorioBalance balance;

    public ServicioPanel(ContextoRed contexto, RepositorioUsuarios usuarios, RepositorioEstadoRed estados,
                         RepositorioAlarmas alarmas, RepositorioBalance balance) {
        this.contexto = contexto;
        this.usuarios = usuarios;
        this.estados = estados;
        this.alarmas = alarmas;
        this.balance = balance;
    }

    public List<CircuitoEstado> zonasAsignadas(long usuarioId) {
        List<Asignacion> asignaciones = usuarios.asignacionesDe(usuarioId);
        Map<String, Estado> estadoPorCircuito = estadoPorCircuito(asignaciones);
        return asignaciones.stream()
                .map(a -> new CircuitoEstado(a.circuitoId(), nombreCircuito(a.circuitoId()), a.zona(),
                        estadoPorCircuito.getOrDefault(a.circuitoId(), Estado.NORMAL)))
                .toList();
    }

    public Optional<CircuitoDetalle> detalleCircuito(long usuarioId, String circuitoId) {
        List<Asignacion> asignaciones = usuarios.asignacionesDe(usuarioId);
        Optional<Asignacion> asignado = asignaciones.stream()
                .filter(a -> a.circuitoId().equals(circuitoId)).findFirst();
        if (asignado.isEmpty()) {
            return Optional.empty();
        }
        Circuito circuito = contexto.exigir().circuito(circuitoId)
                .orElseThrow(() -> new SolicitudInvalidaException(List.of("no existe el circuito " + circuitoId)));
        List<Transformador> transformadores = transformadoresDeCircuito(circuitoId);
        // Una sola consulta: deCircuitos ya trae el estado del circuito Y de sus transformadores.
        List<EstadoEntidad> estadoDelCircuito = estados.deCircuitos(List.of(circuitoId));
        Map<String, Estado> estadoPorTransformador = estadoDelCircuito.stream()
                .filter(e -> e.tipo() == TipoEntidad.TRANSFORMADOR)
                .collect(Collectors.toMap(EstadoEntidad::id, EstadoEntidad::estado));
        Estado estadoCircuito = estadoDelCircuito.stream()
                .filter(e -> e.tipo() == TipoEntidad.CIRCUITO)
                .findFirst().map(EstadoEntidad::estado).orElse(Estado.NORMAL);
        Set<String> conAlarma = alarmas.transformadoresConAlarmaActiva();
        Map<String, ClaseRiesgo> clases = balance.clasesVigentes();
        List<TransformadorEstado> detalle = transformadores.stream()
                .map(t -> aTransformadorEstado(t, estadoPorTransformador, clases, conAlarma))
                .toList();
        return Optional.of(new CircuitoDetalle(circuito.id(), circuito.nombre(), circuito.zona(),
                estadoCircuito, detalle));
    }

    public List<TransformadorEstado> mapaTransformadores() {
        List<Transformador> transformadores = contexto.exigir().transformadores();
        Map<String, Estado> estadoPorTransformador = estadoDirecto(TipoEntidad.TRANSFORMADOR,
                transformadores.stream().map(Transformador::id).toList());
        Set<String> conAlarma = alarmas.transformadoresConAlarmaActiva();
        Map<String, ClaseRiesgo> clases = balance.clasesVigentes();
        return transformadores.stream().map(t -> aTransformadorEstado(t, estadoPorTransformador, clases, conAlarma)).toList();
    }

    public Optional<List<CircuitoEstado>> estadoDeZona(long usuarioId, String zona) {
        List<Asignacion> deLaZona = usuarios.asignacionesDe(usuarioId).stream()
                .filter(a -> a.zona().equals(zona)).toList();
        if (deLaZona.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Estado> estadoPorCircuito = estadoPorCircuito(deLaZona);
        return Optional.of(deLaZona.stream()
                .map(a -> new CircuitoEstado(a.circuitoId(), nombreCircuito(a.circuitoId()), a.zona(),
                        estadoPorCircuito.getOrDefault(a.circuitoId(), Estado.NORMAL)))
                .toList());
    }

    private Map<String, Estado> estadoPorCircuito(List<Asignacion> asignaciones) {
        return estadoDirecto(TipoEntidad.CIRCUITO, asignaciones.stream().map(Asignacion::circuitoId).toList());
    }

    private Map<String, Estado> estadoDirecto(TipoEntidad tipo, List<String> ids) {
        return estados.consultar(tipo, ids).stream().collect(Collectors.toMap(EstadoEntidad::id, EstadoEntidad::estado));
    }

    private List<Transformador> transformadoresDeCircuito(String circuitoId) {
        return contexto.exigir().transformadores().stream()
                .filter(t -> t.circuitoId().equals(circuitoId)).toList();
    }

    private String nombreCircuito(String circuitoId) {
        return contexto.exigir().circuito(circuitoId).map(Circuito::nombre).orElse(circuitoId);
    }

    private static TransformadorEstado aTransformadorEstado(Transformador t, Map<String, Estado> estadoPorTransformador,
                                                             Map<String, ClaseRiesgo> clases, Set<String> conAlarma) {
        return new TransformadorEstado(t.id(), t.nombre(), t.circuitoId(), t.zona(), t.lat(), t.lon(),
                estadoPorTransformador.getOrDefault(t.id(), Estado.NORMAL),
                clases.getOrDefault(t.id(), ClaseRiesgo.NORMAL), conAlarma.contains(t.id()));
    }
}
