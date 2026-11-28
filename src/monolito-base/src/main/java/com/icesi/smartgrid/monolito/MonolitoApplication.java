package com.icesi.smartgrid.monolito;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

/**
 * Monolito base (docs/specs/04-monolito.md): ingesta, persistencia, alarmas y balance
 * en un unico proceso. Toda la configuracion entra por variables de entorno (RNF-02),
 * ver application.yml.
 */
@SpringBootApplication
public class MonolitoApplication {

    public static void main(String[] args) {
        // RNF-05: el driver JDBC fija la zona de cada sesion con la de la JVM
        // (db/postgresql.conf). Se fuerza UTC aqui para no depender de como se lance.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(MonolitoApplication.class, args);
    }
}
