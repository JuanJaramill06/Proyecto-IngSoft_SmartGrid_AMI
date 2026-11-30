package com.icesi.smartgrid.monolito.sesion;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AlmacenSesiones {

    private final Map<String, SesionActiva> sesiones = new ConcurrentHashMap<>();

    public SesionActiva crear(long usuarioId, String nombre, String rol) {
        SesionActiva sesion = new SesionActiva(UUID.randomUUID().toString(), usuarioId, nombre, rol, Instant.now());
        sesiones.put(sesion.token(), sesion);
        return sesion;
    }

    public Optional<SesionActiva> porToken(String token) {
        return Optional.ofNullable(sesiones.get(token));
    }

    public void invalidar(String token) {
        sesiones.remove(token);
    }

    public int cantidadActivas() {
        return sesiones.size();
    }
}
