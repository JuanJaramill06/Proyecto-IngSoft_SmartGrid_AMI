package com.icesi.smartgrid.servidor.balance;

import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.Ejecucion;
import com.icesi.smartgrid.servidor.balance.ServicioBalanceDistribuido.Solicitud;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class BalanceController {

    private final ServicioBalanceDistribuido servicio;
    private final RepositorioBalance resultados;

    public BalanceController(ServicioBalanceDistribuido servicio, RepositorioBalance resultados) {
        this.servicio = servicio;
        this.resultados = resultados;
    }

    @PostMapping("/api/balance/ejecutar")
    public ResponseEntity<?> ejecutar(@RequestBody(required = false) Solicitud solicitud) {
        Solicitud pedida = solicitud == null ? new Solicitud(null, null) : solicitud;
        return servicio.lanzar(pedida)
                .<ResponseEntity<?>>map(e -> ResponseEntity.accepted().body(e))
                .orElseGet(() -> ResponseEntity.status(409).body(Map.of("estado", 409,
                        "motivos", List.of("ya hay un balance en curso; consulte GET /api/balance/ejecucion"))));
    }

    @GetMapping("/api/balance/ejecucion")
    public ResponseEntity<Ejecucion> ultima() {
        return ResponseEntity.of(servicio.ultimaEjecucion());
    }

    @GetMapping("/api/balance/resultados")
    public Map<String, Object> resultados(@RequestParam(required = false) ClaseRiesgo clase) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("transformadores", resultados.transformadores(clase));
        cuerpo.put("circuitos", resultados.circuitos());
        cuerpo.put("hallazgos", resultados.hallazgos());
        return cuerpo;
    }
}
