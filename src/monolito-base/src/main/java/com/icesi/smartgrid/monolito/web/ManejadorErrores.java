package com.icesi.smartgrid.monolito.web;

import com.icesi.smartgrid.monolito.ingesta.CredencialInvalidaException;
import com.icesi.smartgrid.nucleo.persistencia.ErrorPersistencia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Traduce las fallas a los codigos de RF-04 con un cuerpo JSON uniforme:
 * {@code {"estado": 400, "motivos": [...]}}.
 */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    /** RF-01: datagrama (o cualquier peticion) invalido -> 400 con todos los motivos; no se persistio nada. */
    @ExceptionHandler(SolicitudInvalidaException.class)
    public ResponseEntity<Map<String, Object>> invalido(SolicitudInvalidaException e) {
        return respuesta(HttpStatus.BAD_REQUEST, e.motivos());
    }

    /** Clave de dispositivo ausente o invalida (spec 08): el Original no se ejecuta. */
    @ExceptionHandler(CredencialInvalidaException.class)
    public ResponseEntity<Map<String, Object>> credencialInvalida(CredencialInvalidaException e) {
        return respuesta(HttpStatus.UNAUTHORIZED, List.of(e.getMessage()));
    }

    /** Falta un parametro obligatorio (p. ej. {@code ?desde=} en /api/transformadores/{id}/lecturas). */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> parametroFaltante(MissingServletRequestParameterException e) {
        return respuesta(HttpStatus.BAD_REQUEST, List.of(e.getParameterName() + " es obligatorio"));
    }

    /** JSON mal formado o con tipos incorrectos (p. ej. "voltage_rms":"alto"). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> ilegible(HttpMessageNotReadableException e) {
        return respuesta(HttpStatus.BAD_REQUEST, List.of("JSON invalido: " + e.getMostSpecificCause().getMessage()));
    }

    /** Base caida o saturada, o la red aun sin cargar: el dispositivo debe reintentar (503). */
    @ExceptionHandler({ErrorPersistencia.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> noDisponible(RuntimeException e) {
        LOG.warn("servicio no disponible: {}", e.getMessage());
        return respuesta(HttpStatus.SERVICE_UNAVAILABLE, List.of("servicio no disponible, reintente"));
    }

    private static ResponseEntity<Map<String, Object>> respuesta(HttpStatus estado, List<String> motivos) {
        return ResponseEntity.status(estado).body(Map.of("estado", estado.value(), "motivos", motivos));
    }
}
