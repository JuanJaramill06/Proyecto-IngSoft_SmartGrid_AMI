package com.icesi.smartgrid.servidor.carga;

import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Carga;
import com.icesi.smartgrid.servidor.carga.ServicioCargaHistoricos.Solicitud;
import com.icesi.smartgrid.servidor.carga.ServicioCargaListadoRed.Resultado;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class CargaController {

    private final ServicioCargaListadoRed listadoRed;
    private final ServicioCargaHistoricos historicos;

    public CargaController(ServicioCargaListadoRed listadoRed, ServicioCargaHistoricos historicos) {
        this.listadoRed = listadoRed;
        this.historicos = historicos;
    }

    @PostMapping("/api/admin/carga/listado-red")
    public ResponseEntity<Resultado> cargarListadoRed() {
        Resultado resultado = listadoRed.ejecutar();
        return resultado.exito() ? ResponseEntity.ok(resultado) : ResponseEntity.status(502).body(resultado);
    }

    @PostMapping("/api/admin/carga/historicos")
    public ResponseEntity<?> cargarHistoricos(@RequestBody Solicitud solicitud) {
        return historicos.lanzar(solicitud)
                .<ResponseEntity<?>>map(c -> ResponseEntity.accepted().body(c))
                .orElseGet(() -> ResponseEntity.status(409).body(Map.of("estado", 409,
                        "motivos", List.of("ya hay una carga de historicos en curso; "
                                + "consulte GET /api/admin/carga/historicos/estado"))));
    }

    @GetMapping("/api/admin/carga/historicos/estado")
    public ResponseEntity<Carga> estadoHistoricos() {
        return ResponseEntity.of(historicos.ultimaCarga());
    }
}
