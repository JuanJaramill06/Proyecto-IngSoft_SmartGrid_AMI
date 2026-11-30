package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.monolito.ingesta.ServicioIngesta.ResultadoIngesta;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class IngestaController {

    private final ServicioIngesta servicio;
    private final ProxyProteccionIngesta proxy;

    public IngestaController(ServicioIngesta servicio, ProxyProteccionIngesta proxy) {
        this.servicio = servicio;
        this.proxy = proxy;
    }

    @PostMapping("/api/datagramas")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResultadoIngesta recibirDatagrama(@RequestBody DatagramaJson datagrama,
            @RequestHeader(value = ProxyProteccionIngesta.ENCABEZADO_CLAVE, required = false) String clave) {
        proxy.verificarDispositivo(datagrama.meterId(), clave);
        return servicio.recibirDatagrama(datagrama);
    }

    @PostMapping("/api/eventos")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResultadoIngesta recibirEvento(@RequestBody EventoCampoJson evento,
            @RequestHeader(value = ProxyProteccionIngesta.ENCABEZADO_CLAVE, required = false) String clave) {
        proxy.verificarEvento(evento.meterId(), evento.origen(), clave);
        return servicio.recibirEventoDeCampo(evento);
    }
}
