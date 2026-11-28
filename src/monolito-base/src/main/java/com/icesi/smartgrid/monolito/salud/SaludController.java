package com.icesi.smartgrid.monolito.salud;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * RNF-03: cada servicio expone {@code /salud} y responde 200 cuando esta listo.
 * Lo usa el healthcheck de Docker Compose (RF-39). Cuando entre la base de datos
 * (commit 2) se agrega aqui la verificacion de la conexion.
 */
@RestController
public class SaludController {

    @GetMapping("/salud")
    public Map<String, String> salud() {
        return Map.of("estado", "UP", "servicio", "monolito-base");
    }
}
