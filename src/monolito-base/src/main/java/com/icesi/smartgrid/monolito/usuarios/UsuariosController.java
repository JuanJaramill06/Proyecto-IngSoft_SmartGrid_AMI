package com.icesi.smartgrid.monolito.usuarios;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.monolito.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.Usuario;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * CUC "Administrar roles, usuarios y permisos" (spec 08 P1, RF-31): alta y edicion de
 * usuarios. El hash de la clave se calcula aqui con BCrypt antes de pasarla a
 * {@code nucleo} (que no conoce librerias de seguridad, ver {@link RepositorioUsuarios});
 * ni la clave ni el hash se devuelven en ninguna respuesta.
 */
@RestController
public class UsuariosController {

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record UsuarioJson(long id, String nombre, String rol, boolean activo,
                              int intentosFallidos, boolean bloqueado) {
        static UsuarioJson de(Usuario u) {
            return new UsuarioJson(u.id(), u.nombre(), u.rol(), u.activo(), u.intentosFallidos(), u.bloqueado());
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CrearUsuarioJson(String nombre, String clave, String rol) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ActualizarUsuarioJson(String rol, Boolean activo) {
    }

    private final RepositorioUsuarios usuarios;
    private final BCryptPasswordEncoder claves = new BCryptPasswordEncoder();

    public UsuariosController(RepositorioUsuarios usuarios) {
        this.usuarios = usuarios;
    }

    @GetMapping("/api/usuarios")
    public List<UsuarioJson> listar() {
        return usuarios.listar().stream().map(UsuarioJson::de).toList();
    }

    @PostMapping("/api/usuarios")
    public ResponseEntity<UsuarioJson> crear(@RequestBody CrearUsuarioJson cuerpo) {
        validarCreacion(cuerpo);
        long id = usuarios.crear(cuerpo.nombre().trim(), claves.encode(cuerpo.clave()), cuerpo.rol().trim());
        return ResponseEntity.status(201).body(UsuarioJson.de(usuarios.porId(id).orElseThrow()));
    }

    @PutMapping("/api/usuarios/{id}")
    public ResponseEntity<?> actualizar(@PathVariable long id, @RequestBody ActualizarUsuarioJson cuerpo) {
        if (cuerpo.rol() == null || cuerpo.rol().isBlank() || cuerpo.activo() == null) {
            throw new SolicitudInvalidaException(List.of("rol y activo son obligatorios"));
        }
        if (!usuarios.actualizar(id, cuerpo.rol().trim(), cuerpo.activo())) {
            return ResponseEntity.status(404)
                    .body(Map.of("estado", 404, "motivos", List.of("no existe el usuario " + id)));
        }
        return ResponseEntity.ok(UsuarioJson.de(usuarios.porId(id).orElseThrow()));
    }

    private void validarCreacion(CrearUsuarioJson c) {
        List<String> motivos = new ArrayList<>();
        if (c.nombre() == null || c.nombre().isBlank()) {
            motivos.add("nombre es obligatorio");
        }
        if (c.clave() == null || c.clave().isBlank()) {
            motivos.add("clave es obligatoria");
        }
        if (c.rol() == null || c.rol().isBlank()) {
            motivos.add("rol es obligatorio");
        }
        if (!motivos.isEmpty()) {
            throw new SolicitudInvalidaException(motivos);
        }
    }
}
