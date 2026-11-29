package com.icesi.smartgrid.servidor.alarmas;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.servidor.alarmas.ServicioAlarmas.AlarmaJson;
import com.icesi.smartgrid.servidor.alarmas.ServicioAlarmas.Atencion;
import com.icesi.smartgrid.servidor.alarmas.ServicioAlarmas.Normalizacion;
import com.icesi.smartgrid.servidor.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.dominio.EstadoAlarma;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Controlador de alarmas (spec 08): consultar, atender y recibir en tiempo real por SSE.
 * Los operadores eligen sus circuitos con {@code ?circuitos=MT-01,MT-02}; cuando entre la
 * seguridad (aplicacion P0), los circuitos saldran de su {@code asignacion_zona}.
 */
@RestController
public class AlarmasController {

    /** Una conexion SSE dura a lo sumo esto; el navegador (EventSource) reconecta solo. */
    static final Duration DURACION_SSE = Duration.ofMinutes(30);

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AtenderJson(String atendidaPor) {
    }

    private final ServicioAlarmas servicio;
    private final AlarmaSujeto sujeto;

    public AlarmasController(ServicioAlarmas servicio, AlarmaSujeto sujeto) {
        this.servicio = servicio;
        this.sujeto = sujeto;
    }

    /** CUC "Consultar alarmas": {@code GET /api/alarmas?estado=NUEVA&circuitos=MT-01&limite=50}. */
    @GetMapping("/api/alarmas")
    public List<AlarmaJson> consultar(@RequestParam(defaultValue = "NUEVA") EstadoAlarma estado,
                                      @RequestParam(defaultValue = "") Set<String> circuitos,
                                      @RequestParam(defaultValue = "" + ServicioAlarmas.LIMITE_POR_DEFECTO) int limite) {
        return servicio.consultar(estado, circuitos, limite);
    }

    /** CUC "Atender alarma": 200 atendida, 404 no existe, 409 ya la atendio otro operador. */
    @PatchMapping("/api/alarmas/{id}")
    public ResponseEntity<?> atender(@PathVariable long id, @RequestBody AtenderJson cuerpo) {
        if (cuerpo.atendidaPor() == null || cuerpo.atendidaPor().isBlank()) {
            throw new SolicitudInvalidaException(List.of("atendida_por es obligatorio"));
        }
        Atencion resultado = servicio.atender(id, cuerpo.atendidaPor().trim());
        if (resultado instanceof Atencion.Atendida a) {
            return ResponseEntity.ok(a.alarma());
        }
        if (resultado instanceof Atencion.YaAtendida y) {
            return ResponseEntity.status(409).body(Map.of("estado", 409,
                    "motivos", List.of("la alarma ya fue atendida por " + y.alarma().atendidaPor())));
        }
        return ResponseEntity.status(404).body(Map.of("estado", 404, "motivos", List.of("no existe la alarma " + id)));
    }

    /**
     * CUC S-05 paso 6 "Marcar como normalizada" (R15): 200 normalizada, 404 no existe, 409 si
     * no esta en atencion o la atiende otro operador.
     */
    @PatchMapping("/api/alarmas/{id}/normalizada")
    public ResponseEntity<?> normalizar(@PathVariable long id, @RequestBody AtenderJson cuerpo) {
        if (cuerpo.atendidaPor() == null || cuerpo.atendidaPor().isBlank()) {
            throw new SolicitudInvalidaException(List.of("atendida_por es obligatorio"));
        }
        Normalizacion resultado = servicio.normalizar(id, cuerpo.atendidaPor().trim());
        if (resultado instanceof Normalizacion.Normalizada n) {
            return ResponseEntity.ok(n.alarma());
        }
        if (resultado instanceof Normalizacion.NoPermitida p) {
            String motivo = "NUEVA".equals(p.alarma().estado()) ? "la alarma debe atenderse antes de normalizarla"
                    : "NORMALIZADA".equals(p.alarma().estado()) ? "la alarma ya esta normalizada"
                    : "la alarma la atiende " + p.alarma().atendidaPor();
            return ResponseEntity.status(409).body(Map.of("estado", 409, "motivos", List.of(motivo)));
        }
        return ResponseEntity.status(404).body(Map.of("estado", 404, "motivos", List.of("no existe la alarma " + id)));
    }

    /** CUC "Notificar la alarma": suscripcion SSE (Observer, {@code attach}). */
    @GetMapping(value = "/api/alarmas/stream", produces = "text/event-stream")
    public SseEmitter suscribir(@RequestParam(defaultValue = "") Set<String> circuitos) {
        SesionOperadorSSE sesion = new SesionOperadorSSE(new SseEmitter(DURACION_SSE.toMillis()), circuitos, sujeto);
        sujeto.attach(sesion);
        return sesion.emisor();
    }
}
