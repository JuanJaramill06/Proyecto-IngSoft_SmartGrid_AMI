package com.icesi.smartgrid.monolito.usuarios;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.monolito.sesion.SesionActiva;
import com.icesi.smartgrid.monolito.web.ProxyProteccionApi;
import com.icesi.smartgrid.monolito.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.Asignacion;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * CUC "Asignar circuitos y zonas" y "Consultar asignacion de zona" (spec 08 P1). La zona se
 * toma siempre del circuito en {@code RepositorioUsuarios.asignarCircuito}, nunca de lo que
 * mande el cliente: ningun endpoint inyecta un dato de red que no venga ya de la base. "Mia"
 * se toma de la sesion que deja {@link ProxyProteccionApi} (RF-31), no de un parametro: asi
 * un operador no puede pedir la zona de otro.
 */
@RestController
public class AsignacionesController {

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AsignacionJson(String usuario, String circuito) {
    }

    private final RepositorioUsuarios usuarios;

    public AsignacionesController(RepositorioUsuarios usuarios) {
        this.usuarios = usuarios;
    }

    @PutMapping("/api/asignaciones")
    public List<Asignacion> asignar(@RequestBody AsignacionJson cuerpo) {
        if (cuerpo.usuario() == null || cuerpo.usuario().isBlank()
                || cuerpo.circuito() == null || cuerpo.circuito().isBlank()) {
            throw new SolicitudInvalidaException(List.of("usuario y circuito son obligatorios"));
        }
        long usuarioId = idDe(cuerpo.usuario());
        try {
            usuarios.asignarCircuito(usuarioId, cuerpo.circuito().trim());
        } catch (IllegalArgumentException e) {
            throw new SolicitudInvalidaException(List.of(e.getMessage()));
        }
        return usuarios.asignacionesDe(usuarioId);
    }

    @GetMapping("/api/asignaciones/mia")
    public List<Asignacion> mia(@RequestAttribute(ProxyProteccionApi.ATRIBUTO_SESION) SesionActiva sesion) {
        return usuarios.asignacionesDe(sesion.usuarioId());
    }

    private long idDe(String nombre) {
        return usuarios.porNombre(nombre)
                .orElseThrow(() -> new SolicitudInvalidaException(List.of("no existe el usuario " + nombre)))
                .id();
    }
}
