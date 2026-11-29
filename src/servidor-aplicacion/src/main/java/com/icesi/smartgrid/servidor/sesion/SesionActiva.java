package com.icesi.smartgrid.servidor.sesion;

import java.time.Instant;

/** Sesion de un usuario autenticado (RF-31): el token es el que ve el cliente, nunca la clave. */
public record SesionActiva(String token, long usuarioId, String nombre, String rol, Instant creadaEn) {
}
