package com.icesi.smartgrid.servidor.sesion;

import java.time.Instant;

public record SesionActiva(String token, long usuarioId, String nombre, String rol, Instant creadaEn) {
}
