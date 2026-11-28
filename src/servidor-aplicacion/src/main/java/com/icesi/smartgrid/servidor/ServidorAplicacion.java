package com.icesi.smartgrid.servidor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

/**
 * Servidor de aplicacion del lado distribuido (docs/specs/07-distribuido.md,
 * 08-aplicacion.md): misma API que el monolito (RF-13), detras de nginx. Balance y cargas
 * (este commit, A) reparten el trabajo con {@code maestro-analitica}/{@code worker-balance};
 * sesion, alarmas, SSE, atender y catalogo (B) se agregan despues en el mismo modulo.
 */
@SpringBootApplication
public class ServidorAplicacion {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(ServidorAplicacion.class, args);
    }
}
