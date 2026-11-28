package com.icesi.smartgrid.servidor.salud;

import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.servidor.red.ContextoRed;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RNF-03: {@code /salud} responde 200 solo si la base responde y la topologia esta en
 * memoria; si no, 503 con el motivo (lo usa el healthcheck de Compose, RF-39).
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
        cuerpo.put("servicio", "servidor-aplicacion");

        boolean baseOk = baseDeDatosResponde();
        boolean redOk = baseOk && contexto.intentarCargar();
        cuerpo.put("baseDatos", baseOk ? "UP" : "DOWN");
        cuerpo.put("red", redOk ? "CARGADA" : "SIN_CARGAR");
        contexto.actual().ifPresent(topologia -> {
            cuerpo.put("circuitos", topologia.totalCircuitos());
            cuerpo.put("transformadores", topologia.totalTransformadores());
            cuerpo.put("medidores", topologia.totalMedidores());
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
