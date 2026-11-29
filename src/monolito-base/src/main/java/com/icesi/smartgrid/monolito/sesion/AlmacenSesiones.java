package com.icesi.smartgrid.monolito.sesion;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sesiones activas en memoria (RF-31): un solo proceso (RNF-10), sin Redis ni base de datos
 * para esto. El Proxy de proteccion de cada endpoint (13 S2, pendiente de conectar aqui)
 * resuelve el token con {@link #porToken(String)}.
 */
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
