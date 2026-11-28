package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.ingesta.ServicioIngesta.ResultadoIngesta;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controlador de ingesta (MVC "Skinny Controller": recibe el JSON y delega en el modelo).
 * RF-04: 202 aceptado, 400 invalido (ver {@code ManejadorErrores}), 503 no disponible.
 * En el monolito el 202 llega DESPUES de persistir (RF-10).
 */
@RestController
public class IngestaController {

    private final ServicioIngesta servicio;

    public IngestaController(ServicioIngesta servicio) {
        this.servicio = servicio;
    }

    /** CUC "Transmitir telemetria" y "Registrar evento" (medidores, macromedidores, terminales). */
    @PostMapping("/api/datagramas")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResultadoIngesta recibirDatagrama(@RequestBody DatagramaJson datagrama) {
        return servicio.recibirDatagrama(datagrama);
    }

    /** CUC "Registrar evento" desde una terminal de campo o un reporte de cuadrilla. */
    @PostMapping("/api/eventos")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResultadoIngesta recibirEvento(@RequestBody EventoCampoJson evento) {
        return servicio.recibirEventoDeCampo(evento);
    }
}
