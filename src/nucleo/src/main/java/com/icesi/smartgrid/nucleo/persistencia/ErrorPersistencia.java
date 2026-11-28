package com.icesi.smartgrid.nucleo.persistencia;

/**
 * Falla de acceso a datos (docs/specs/02-nucleo-dominio.md, paquete {@code persistencia}).
 * Envuelve la {@link java.sql.SQLException} para que el codigo que usa los repositorios
 * (monolito, consumidor, workers) no dependa de JDBC; la causa original se conserva.
 */
public class ErrorPersistencia extends RuntimeException {

    public ErrorPersistencia(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
