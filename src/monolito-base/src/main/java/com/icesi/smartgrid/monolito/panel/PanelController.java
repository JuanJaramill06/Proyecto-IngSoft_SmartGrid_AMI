package com.icesi.smartgrid.monolito.panel;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.monolito.panel.ServicioPanel.CircuitoDetalle;
import com.icesi.smartgrid.monolito.panel.ServicioPanel.CircuitoEstado;
import com.icesi.smartgrid.monolito.panel.ServicioPanel.TransformadorEstado;
import com.icesi.smartgrid.monolito.sesion.SesionActiva;
import com.icesi.smartgrid.monolito.web.ProxyProteccionApi;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * CUC "Visualizar zonas asignadas", "Consultar detalle circuito" y "Visualizar estado de la
 * red" (spec 08 P1, RF-32/RF-35b/RF-35c). Todo se toma de la sesion ({@link ProxyProteccionApi}),
 * nunca de un parametro: un operador no puede pedir el panel de otra zona cambiando la URL
 * (AC-08-5).
 */
@RestController
public class PanelController {

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CircuitoEstadoJson(String circuitoId, String nombre, String zona, String estado) {
        static CircuitoEstadoJson de(CircuitoEstado c) {
            return new CircuitoEstadoJson(c.circuitoId(), c.nombre(), c.zona(), c.estado().name());
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record TransformadorEstadoJson(String id, String nombre, String circuitoId, String zona,
                                          Double lat, Double lon, String estado, String clase, boolean alarmaActiva) {
        static TransformadorEstadoJson de(TransformadorEstado t) {
            return new TransformadorEstadoJson(t.id(), t.nombre(), t.circuitoId(), t.zona(), t.lat(), t.lon(),
                    t.estado().name(), t.clase().name(), t.alarmaActiva());
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CircuitoDetalleJson(String id, String nombre, String zona, String estado,
                                      List<TransformadorEstadoJson> transformadores) {
        static CircuitoDetalleJson de(CircuitoDetalle c) {
            return new CircuitoDetalleJson(c.id(), c.nombre(), c.zona(), c.estado().name(),
                    c.transformadores().stream().map(TransformadorEstadoJson::de).toList());
        }
    }

    private final ServicioPanel panel;

    public PanelController(ServicioPanel panel) {
        this.panel = panel;
    }

    @GetMapping("/api/zonas/asignadas")
    public List<CircuitoEstadoJson> zonasAsignadas(@RequestAttribute(ProxyProteccionApi.ATRIBUTO_SESION) SesionActiva sesion) {
        return panel.zonasAsignadas(sesion.usuarioId()).stream().map(CircuitoEstadoJson::de).toList();
    }

    @GetMapping("/api/circuitos/{id}")
    public ResponseEntity<?> detalleCircuito(@RequestAttribute(ProxyProteccionApi.ATRIBUTO_SESION) SesionActiva sesion,
                                             @PathVariable String id) {
        return panel.detalleCircuito(sesion.usuarioId(), id)
                .<ResponseEntity<?>>map(c -> ResponseEntity.ok(CircuitoDetalleJson.de(c)))
                .orElseGet(() -> ResponseEntity.status(403).body(Map.of("estado", 403,
                        "motivos", List.of("el circuito " + id + " no esta en su zona asignada"))));
    }

    @GetMapping("/api/mapa/transformadores")
    public List<TransformadorEstadoJson> mapa() {
        return panel.mapaTransformadores().stream().map(TransformadorEstadoJson::de).toList();
    }

    @GetMapping("/api/estado")
    public ResponseEntity<?> estado(@RequestAttribute(ProxyProteccionApi.ATRIBUTO_SESION) SesionActiva sesion,
                                    @RequestParam(required = false) String zona) {
        if (zona == null || zona.isBlank()) {
            return ResponseEntity.ok(zonasAsignadas(sesion));
        }
        return panel.estadoDeZona(sesion.usuarioId(), zona)
                .<ResponseEntity<?>>map(lista -> ResponseEntity.ok(lista.stream().map(CircuitoEstadoJson::de).toList()))
                .orElseGet(() -> ResponseEntity.status(403).body(Map.of("estado", 403,
                        "motivos", List.of("la zona " + zona + " no esta asignada a este operador"))));
    }
}
