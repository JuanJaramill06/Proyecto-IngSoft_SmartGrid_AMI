package com.icesi.smartgrid.monolito.salud;

import com.icesi.smartgrid.monolito.red.ContextoRed;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RNF-03: {@code /salud} responde 200 solo cuando el servicio esta listo de verdad: la base
 * responde y la topologia y el catalogo estan en memoria. Si no, 503 con el motivo. Lo usa
 * el healthcheck de Docker Compose (RF-39).
 */
@RestController
public class SaludController {

    private final EjecutorSql sql;
    private final ContextoRed contexto;

    public SaludController(EjecutorSql sql, ContextoRed contexto) {
        this.sql = sql;
        this.contexto = contexto;
    }

    @GetMapping("/salud")
    public ResponseEntity<Map<String, Object>> salud() {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("servicio", "monolito-base");

        boolean baseOk = baseDeDatosResponde();
        boolean redOk = baseOk && contexto.intentarCargar();
        cuerpo.put("baseDatos", baseOk ? "UP" : "DOWN");
        cuerpo.put("red", redOk ? "CARGADA" : "SIN_CARGAR");
        contexto.actual().ifPresent(e -> {
            TopologiaEnMemoria t = e.topologia();
            cuerpo.put("circuitos", t.totalCircuitos());
            cuerpo.put("transformadores", t.totalTransformadores());
            cuerpo.put("medidores", t.totalMedidores());
            cuerpo.put("eventosActivos", e.catalogo().eventosActivos().size());
        });

        boolean listo = baseOk && redOk;
        cuerpo.put("estado", listo ? "UP" : "DOWN");
        return ResponseEntity.status(listo ? 200 : 503).body(cuerpo);
    }

    private boolean baseDeDatosResponde() {
        try {
            return sql.consultar("SELECT 1", fila -> fila.getInt(1)).equals(java.util.List.of(1));
        } catch (RuntimeException e) {
            return false;
        }
    }
}
