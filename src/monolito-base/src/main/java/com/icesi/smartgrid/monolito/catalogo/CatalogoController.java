package com.icesi.smartgrid.monolito.catalogo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.monolito.web.SolicitudInvalidaException;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo.EntradaCatalogo;
import org.springframework.http.ResponseEntity;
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
 * CUC "Administrar lista de eventos" (spec 08 P0, RF-33): alta y edicion de codigos del
 * catalogo. Cada cambio llama a {@link ContextoRed#recargarCatalogo()} para que el Validador
 * lo vea sin reiniciar el servicio.
 */
@RestController
public class CatalogoController {

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CatalogoJson(String codigo, String descripcion, boolean esCritico, boolean activo) {
        static CatalogoJson de(EntradaCatalogo e) {
            return new CatalogoJson(e.codigo(), e.descripcion(), e.esCritico(), e.activo());
        }
    }

    private final RepositorioCatalogo catalogo;
    private final ContextoRed contexto;

    public CatalogoController(RepositorioCatalogo catalogo, ContextoRed contexto) {
        this.catalogo = catalogo;
        this.contexto = contexto;
    }

    @GetMapping("/api/catalogo-eventos")
    public List<CatalogoJson> listar() {
        return catalogo.listar().stream().map(CatalogoJson::de).toList();
    }

    @PostMapping("/api/catalogo-eventos")
    public ResponseEntity<?> crear(@RequestBody CatalogoJson cuerpo) {
        validar(cuerpo);
        if (catalogo.buscar(cuerpo.codigo()).isPresent()) {
            return ResponseEntity.status(409).body(Map.of("estado", 409,
                    "motivos", List.of("ya existe el codigo " + cuerpo.codigo())));
        }
        EntradaCatalogo entrada = new EntradaCatalogo(cuerpo.codigo(), cuerpo.descripcion(), cuerpo.esCritico(), cuerpo.activo());
        catalogo.guardar(entrada);
        contexto.recargarCatalogo();
        return ResponseEntity.status(201).body(CatalogoJson.de(entrada));
    }

    @PutMapping("/api/catalogo-eventos/{codigo}")
    public ResponseEntity<?> actualizar(@PathVariable String codigo, @RequestBody CatalogoJson cuerpo) {
        validarEdicion(codigo, cuerpo);
        if (catalogo.buscar(codigo).isEmpty()) {
            return ResponseEntity.status(404)
                    .body(Map.of("estado", 404, "motivos", List.of("no existe el codigo " + codigo)));
        }
        EntradaCatalogo entrada = new EntradaCatalogo(codigo, cuerpo.descripcion(), cuerpo.esCritico(), cuerpo.activo());
        catalogo.guardar(entrada);
        contexto.recargarCatalogo();
        return ResponseEntity.ok(CatalogoJson.de(entrada));
    }

    private static void validar(CatalogoJson c) {
        List<String> motivos = new ArrayList<>();
        if (c.codigo() == null || !c.codigo().matches("^[A-Z][A-Z0-9_]*$")) {
            motivos.add("codigo es obligatorio y debe ser mayusculas (p. ej. VOLTAGE_SAG)");
        }
        if (c.descripcion() == null || c.descripcion().isBlank()) {
            motivos.add("descripcion es obligatoria");
        }
        if (!motivos.isEmpty()) {
            throw new SolicitudInvalidaException(motivos);
        }
        validarNormalFijo(c.codigo(), c);
    }

    private static void validarEdicion(String codigo, CatalogoJson c) {
        List<String> motivos = new ArrayList<>();
        if (c.descripcion() == null || c.descripcion().isBlank()) {
            motivos.add("descripcion es obligatoria");
        }
        if (!motivos.isEmpty()) {
            throw new SolicitudInvalidaException(motivos);
        }
        validarNormalFijo(codigo, c);
    }

    /** NORMAL siempre activo y nunca critico (db/init.sql, catalogo_normal_fijo). */
    private static void validarNormalFijo(String codigo, CatalogoJson c) {
        if ("NORMAL".equals(codigo) && (c.esCritico() || !c.activo())) {
            throw new SolicitudInvalidaException(List.of("NORMAL siempre esta activo y nunca es critico"));
        }
    }
}
