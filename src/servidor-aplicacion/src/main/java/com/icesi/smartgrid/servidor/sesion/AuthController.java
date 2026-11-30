package com.icesi.smartgrid.servidor.sesion;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.servidor.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.IntentoFallido;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.Usuario;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
public class AuthController {

    private static final Logger LOG = LoggerFactory.getLogger(AuthController.class);
    private static final Logger AUDITORIA = LoggerFactory.getLogger("auditoria.login");

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record LoginJson(String nombre, String clave) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SesionJson(String token, String nombre, String rol) {
        static SesionJson de(SesionActiva s) {
            return new SesionJson(s.token(), s.nombre(), s.rol());
        }
    }

    private final RepositorioUsuarios usuarios;
    private final AlmacenSesiones sesiones;
    private final BCryptPasswordEncoder claves = new BCryptPasswordEncoder();

    public AuthController(RepositorioUsuarios usuarios, AlmacenSesiones sesiones) {
        this.usuarios = usuarios;
        this.sesiones = sesiones;
    }

    @PostMapping("/api/auth/login")
    public ResponseEntity<?> login(@RequestBody LoginJson cuerpo, HttpServletRequest peticion) {
        if (cuerpo.nombre() == null || cuerpo.nombre().isBlank() || cuerpo.clave() == null || cuerpo.clave().isBlank()) {
            throw new SolicitudInvalidaException(List.of("nombre y clave son obligatorios"));
        }
        String ip = peticion.getRemoteAddr();
        Optional<Usuario> usuario = usuarios.porNombre(cuerpo.nombre());
        boolean credencialesOk = usuario.isPresent() && usuario.get().puedeIngresar()
                && claves.matches(cuerpo.clave(), usuario.get().hashClave());

        if (!credencialesOk) {
            boolean bloqueada = usuarios.registrarIntentoFallido(cuerpo.nombre())
                    .map(IntentoFallido::bloqueada).orElse(false);
            AUDITORIA.warn("login fallido: usuario={} ip={} bloqueada={}", cuerpo.nombre(), ip, bloqueada);
            if (bloqueada) {
                LOG.warn("ALERTA ADMIN: cuenta bloqueada tras 5 intentos fallidos consecutivos: usuario={}",
                        cuerpo.nombre());
            }
            return ResponseEntity.status(401)
                    .body(Map.of("estado", 401, "motivos", List.of("usuario o clave invalidos")));
        }

        Usuario u = usuario.get();
        usuarios.registrarIngresoExitoso(u.id());
        AUDITORIA.info("login exitoso: usuario={} ip={}", cuerpo.nombre(), ip);
        return ResponseEntity.ok(SesionJson.de(sesiones.crear(u.id(), u.nombre(), u.rol())));
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String autorizacion) {
        token(autorizacion).ifPresent(sesiones::invalidar);
        return ResponseEntity.noContent().build();
    }

    private static Optional<String> token(String encabezadoAutorizacion) {
        if (encabezadoAutorizacion != null && encabezadoAutorizacion.startsWith("Bearer ")) {
            return Optional.of(encabezadoAutorizacion.substring("Bearer ".length()));
        }
        return Optional.empty();
    }
}
