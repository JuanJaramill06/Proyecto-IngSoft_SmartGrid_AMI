package com.icesi.smartgrid.servidor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

/**
 * Servidor de aplicacion del lado distribuido (docs/specs/07-distribuido.md,
 * 08-aplicacion.md): misma API que el monolito (RF-13), detras de nginx. Balance, cargas y
 * CRUD de usuarios/asignaciones (A) reparten el trabajo con
 * {@code maestro-analitica}/{@code worker-balance}; alarmas (B) usa el sondeo periodico de
 * {@code AlarmaSujeto} (D-30, @EnableScheduling); sesion y catalogo de eventos (B) quedan
 * pendientes.
 */
@SpringBootApplication
@EnableScheduling
public class ServidorAplicacion {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(ServidorAplicacion.class, args);
    }
}
