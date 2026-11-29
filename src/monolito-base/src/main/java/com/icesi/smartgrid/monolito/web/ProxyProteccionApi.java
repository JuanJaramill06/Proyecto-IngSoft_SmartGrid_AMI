package com.icesi.smartgrid.monolito.web;

import com.icesi.smartgrid.monolito.sesion.AlmacenSesiones;
import com.icesi.smartgrid.monolito.sesion.SesionActiva;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Proxy (Protection Proxy, 13 S1), participante {@code Proxy} del lado {@code servidor-aplicacion}
 * (el de {@code receptor-datagramas} para dispositivos es {@code ProxyProteccionIngesta}, aparte):
 * exige sesion (RF-31) y el permiso del rol en {@code rol_permiso} (RF-35e) antes de llegar al
 * {@code Original} (el controlador). Las rutas que no aparecen en {@link #REGLAS} quedan
 * publicas (p. ej. {@code /salud}, {@code /api/auth/*}).
 *
 * <p>Atributo que deja en la peticion para quien lo necesite (p. ej. "mi" zona en
 * {@code AsignacionesController}): {@value #ATRIBUTO_SESION}.</p>
 */
@Component
public class ProxyProteccionApi implements HandlerInterceptor {

    public static final String ATRIBUTO_SESION = "sesion";

    /** Metodo + patron (AntPathMatcher) -> permiso exigido en {@code rol_permiso} (db/init.sql). */
    private record Regla(String metodo, String patron, String permiso) {
    }

    private static final List<Regla> REGLAS = List.of(
            new Regla("GET", "/api/usuarios", "USUARIOS_ADMINISTRAR"),
            new Regla("POST", "/api/usuarios", "USUARIOS_ADMINISTRAR"),
            new Regla("PUT", "/api/usuarios/*", "USUARIOS_ADMINISTRAR"),
            new Regla("GET", "/api/roles", "USUARIOS_ADMINISTRAR"),
            new Regla("POST", "/api/roles", "USUARIOS_ADMINISTRAR"),
            new Regla("GET", "/api/permisos", "USUARIOS_ADMINISTRAR"),
            new Regla("POST", "/api/permisos", "USUARIOS_ADMINISTRAR"),
            new Regla("DELETE", "/api/permisos", "USUARIOS_ADMINISTRAR"),
            new Regla("PUT", "/api/asignaciones", "ASIGNACION_ADMINISTRAR"),
            new Regla("GET", "/api/asignaciones/mia", "ASIGNACION_CONSULTAR"),
            new Regla("GET", "/api/catalogo-eventos", "CATALOGO_ADMINISTRAR"),
            new Regla("POST", "/api/catalogo-eventos", "CATALOGO_ADMINISTRAR"),
            new Regla("PUT", "/api/catalogo-eventos/*", "CATALOGO_ADMINISTRAR"),
            new Regla("GET", "/api/zonas/asignadas", "ESTADO_RED_CONSULTAR"),
            new Regla("GET", "/api/circuitos/*", "ESTADO_RED_CONSULTAR"),
            new Regla("GET", "/api/mapa/transformadores", "ESTADO_RED_CONSULTAR"),
            new Regla("GET", "/api/estado", "ESTADO_RED_CONSULTAR"),
            new Regla("GET", "/api/transformadores/*/lecturas", "LECTURAS_CONSULTAR"),
            new Regla("GET", "/api/alarmas", "ALARMAS_CONSULTAR"),
            new Regla("GET", "/api/alarmas/stream", "ALARMAS_CONSULTAR"),
            new Regla("PATCH", "/api/alarmas/*", "ALARMAS_ATENDER"),
            new Regla("PATCH", "/api/alarmas/*/normalizada", "ALARMAS_ATENDER"),
            new Regla("POST", "/api/balance/ejecutar", "BALANCE_EJECUTAR"),
            new Regla("GET", "/api/balance/resultados", "BALANCE_CONSULTAR"),
            new Regla("GET", "/api/balance/ejecucion", "BALANCE_CONSULTAR"),
            new Regla("POST", "/api/admin/carga/listado-red", "CARGAS_EJECUTAR"),
            new Regla("POST", "/api/admin/carga/historicos", "CARGAS_EJECUTAR"),
            new Regla("GET", "/api/admin/carga/historicos/estado", "CARGAS_EJECUTAR"));

    private static final String RUTA_STREAM = "/api/alarmas/stream";
    private static final AntPathMatcher PATRONES = new AntPathMatcher();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AlmacenSesiones sesiones;
    private final RepositorioUsuarios usuarios;

    public ProxyProteccionApi(AlmacenSesiones sesiones, RepositorioUsuarios usuarios) {
        this.sesiones = sesiones;
        this.usuarios = usuarios;
    }

    @Override
    public boolean preHandle(HttpServletRequest peticion, HttpServletResponse respuesta, Object manejador)
            throws IOException {
        Optional<String> permiso = permisoRequerido(peticion.getMethod(), peticion.getRequestURI());
        if (permiso.isEmpty()) {
            return true;
        }
        Optional<String> token = token(peticion.getHeader("Authorization"));
        if (token.isEmpty() && RUTA_STREAM.equals(peticion.getRequestURI())) {
            // EventSource (SSE) del navegador no puede mandar encabezados: solo para el stream
            // de alarmas se acepta el token como parametro ?token=...
            token = Optional.ofNullable(peticion.getParameter("token")).filter(t -> !t.isBlank());
        }
        Optional<SesionActiva> sesion = token.flatMap(sesiones::porToken);
        if (sesion.isEmpty()) {
            escribir(respuesta, 401, "falta iniciar sesion o el token no es valido");
            return false;
        }
        if (!usuarios.tienePermiso(sesion.get().nombre(), permiso.get())) {
            escribir(respuesta, 403, "el rol " + sesion.get().rol() + " no tiene permiso para esta operacion");
            return false;
        }
        peticion.setAttribute(ATRIBUTO_SESION, sesion.get());
        return true;
    }

    private static Optional<String> permisoRequerido(String metodo, String ruta) {
        return REGLAS.stream()
                .filter(r -> r.metodo().equals(metodo) && PATRONES.match(r.patron(), ruta))
                .map(Regla::permiso)
                .findFirst();
    }

    private static Optional<String> token(String encabezadoAutorizacion) {
        if (encabezadoAutorizacion != null && encabezadoAutorizacion.startsWith("Bearer ")) {
            return Optional.of(encabezadoAutorizacion.substring("Bearer ".length()));
        }
        return Optional.empty();
    }

    private static void escribir(HttpServletResponse respuesta, int estado, String motivo) throws IOException {
        respuesta.setStatus(estado);
        respuesta.setContentType("application/json");
        respuesta.getWriter().write(JSON.writeValueAsString(Map.of("estado", estado, "motivos", List.of(motivo))));
    }
}
