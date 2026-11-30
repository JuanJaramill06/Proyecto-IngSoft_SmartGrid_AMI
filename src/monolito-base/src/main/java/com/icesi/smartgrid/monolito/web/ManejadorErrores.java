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

@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler(SolicitudInvalidaException.class)
    public ResponseEntity<Map<String, Object>> invalido(SolicitudInvalidaException e) {
        return respuesta(HttpStatus.BAD_REQUEST, e.motivos());
    }

    @ExceptionHandler(CredencialInvalidaException.class)
    public ResponseEntity<Map<String, Object>> credencialInvalida(CredencialInvalidaException e) {
        return respuesta(HttpStatus.UNAUTHORIZED, List.of(e.getMessage()));
    }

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
