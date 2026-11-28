package com.icesi.smartgrid.monolito;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Monolito base (docs/specs/04-monolito.md): ingesta, persistencia, alarmas y balance
 * en un unico proceso. Toda la configuracion entra por variables de entorno (RNF-02),
 * ver application.yml.
 */
@SpringBootApplication
public class MonolitoApplication {

    public static void main(String[] args) {
        SpringApplication.run(MonolitoApplication.class, args);
    }
}
