package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.ingesta.ServicioIngesta.ResultadoIngesta;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controlador de ingesta (MVC "Skinny Controller": recibe el JSON y delega en el modelo).
 * RF-04: 202 aceptado, 400 invalido, 401 clave de dispositivo invalida (ver
 * {@code ManejadorErrores}), 503 no disponible. En el monolito el 202 llega DESPUES de
 * persistir (RF-10). La clave de dispositivo (spec 08) se verifica ANTES de tocar el modelo,
 * igual que {@code ProxyProteccionIngesta} del distribuido (RF-13), via
 * {@link ProxyProteccionIngesta}.
 */
@RestController
public class IngestaController {

    private final ServicioIngesta servicio;
    private final ProxyProteccionIngesta proxy;

    public IngestaController(ServicioIngesta servicio, ProxyProteccionIngesta proxy) {
        this.servicio = servicio;
        this.proxy = proxy;
    }

    /** CUC "Transmitir telemetria" y "Registrar evento" (medidores, macromedidores, terminales). */
    @PostMapping("/api/datagramas")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResultadoIngesta recibirDatagrama(@RequestBody DatagramaJson datagrama,
            @RequestHeader(value = ProxyProteccionIngesta.ENCABEZADO_CLAVE, required = false) String clave) {
        proxy.verificarDispositivo(datagrama.meterId(), clave);
        return servicio.recibirDatagrama(datagrama);
    }

    /** CUC "Registrar evento" desde una terminal de campo o un reporte de cuadrilla. */
    @PostMapping("/api/eventos")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResultadoIngesta recibirEvento(@RequestBody EventoCampoJson evento,
            @RequestHeader(value = ProxyProteccionIngesta.ENCABEZADO_CLAVE, required = false) String clave) {
        proxy.verificarEvento(evento.meterId(), evento.origen(), clave);
        return servicio.recibirEventoDeCampo(evento);
    }
}
