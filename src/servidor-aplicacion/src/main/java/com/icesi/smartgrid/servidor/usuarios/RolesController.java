package com.icesi.smartgrid.servidor.usuarios;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.servidor.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
public class RolesController {

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CrearRolJson(String codigo, String descripcion) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PermisoJson(String rol, String permiso) {
    }

    private final RepositorioUsuarios usuarios;

    public RolesController(RepositorioUsuarios usuarios) {
        this.usuarios = usuarios;
    }

    @GetMapping("/api/roles")
    public List<String> roles() {
        return usuarios.roles();
    }

    @PostMapping("/api/roles")
    public ResponseEntity<Void> crear(@RequestBody CrearRolJson cuerpo) {
        if (cuerpo.codigo() == null || cuerpo.codigo().isBlank()) {
            throw new SolicitudInvalidaException(List.of("codigo es obligatorio"));
        }
        usuarios.crearRol(cuerpo.codigo().trim(), cuerpo.descripcion());
        return ResponseEntity.status(201).build();
    }

    @GetMapping("/api/permisos")
    public Set<String> permisos(@RequestParam String rol) {
        return usuarios.permisosDeRol(rol);
    }

    @PostMapping("/api/permisos")
    public ResponseEntity<Void> otorgar(@RequestBody PermisoJson cuerpo) {
        validar(cuerpo);
        usuarios.otorgarPermiso(cuerpo.rol().trim(), cuerpo.permiso().trim());
        return ResponseEntity.status(201).build();
    }

    @DeleteMapping("/api/permisos")
    public ResponseEntity<Void> quitar(@RequestParam String rol, @RequestParam String permiso) {
        usuarios.quitarPermiso(rol, permiso);
        return ResponseEntity.noContent().build();
    }

    private void validar(PermisoJson c) {
        if (c.rol() == null || c.rol().isBlank() || c.permiso() == null || c.permiso().isBlank()) {
            throw new SolicitudInvalidaException(List.of("rol y permiso son obligatorios"));
        }
    }
}
