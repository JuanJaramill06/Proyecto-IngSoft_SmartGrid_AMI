package com.icesi.smartgrid.servidor.web;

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
 * Misma traduccion que el monolito (RF-13, RF-04): base caida o saturada, o la red aun sin
 * cargar ({@code ContextoRed.exigir()}), es 503 (el dispositivo/cliente reintenta), no un 500
 * generico de Spring. Los endpoints de usuarios/roles/permisos/asignaciones (08 P1) agregan
 * {@link SolicitudInvalidaException} para el 400 con todos los motivos.
 */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler(SolicitudInvalidaException.class)
    public ResponseEntity<Map<String, Object>> invalido(SolicitudInvalidaException e) {
        return respuesta(HttpStatus.BAD_REQUEST, e.motivos());
    }

    /** Falta un parametro obligatorio (p. ej. {@code ?desde=} en /api/transformadores/{id}/lecturas). */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> parametroFaltante(MissingServletRequestParameterException e) {
        return respuesta(HttpStatus.BAD_REQUEST, List.of(e.getParameterName() + " es obligatorio"));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> ilegible(HttpMessageNotReadableException e) {
        return respuesta(HttpStatus.BAD_REQUEST, List.of("JSON invalido: " + e.getMostSpecificCause().getMessage()));
    }

    @ExceptionHandler({ErrorPersistencia.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> noDisponible(RuntimeException e) {
        LOG.warn("servicio no disponible: {}", e.getMessage());
        return respuesta(HttpStatus.SERVICE_UNAVAILABLE, List.of("servicio no disponible, reintente"));
    }

    private static ResponseEntity<Map<String, Object>> respuesta(HttpStatus estado, List<String> motivos) {
        return ResponseEntity.status(estado).body(Map.of("estado", estado.value(), "motivos", motivos));
    }
}
