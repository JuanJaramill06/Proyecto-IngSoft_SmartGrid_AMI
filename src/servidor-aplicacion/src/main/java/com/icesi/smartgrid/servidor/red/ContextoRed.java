package com.icesi.smartgrid.servidor.red;

import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class ContextoRed {

    private static final Logger LOG = LoggerFactory.getLogger(ContextoRed.class);

    private final RepositorioTopologia repositorioTopologia;
    private final AtomicReference<TopologiaEnMemoria> topologia = new AtomicReference<>();

    public ContextoRed(RepositorioTopologia repositorioTopologia) {
        this.repositorioTopologia = repositorioTopologia;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        intentarCargar();
    }

    public boolean intentarCargar() {
        if (topologia.get() != null) {
            return true;
        }
        try {
            recargar();
            return true;
        } catch (RuntimeException e) {
            LOG.warn("no se pudo cargar la topologia; se reintenta en /salud: {}", e.getMessage());
            return false;
        }
    }

    public void recargar() {
        TopologiaEnMemoria cargada = repositorioTopologia.cargar();
        topologia.set(cargada);
        LOG.info("red cargada: {} circuitos, {} transformadores, {} medidores",
                cargada.totalCircuitos(), cargada.totalTransformadores(), cargada.totalMedidores());
    }

    public Optional<TopologiaEnMemoria> actual() {
        return Optional.ofNullable(topologia.get());
    }

    public TopologiaEnMemoria exigir() {
        TopologiaEnMemoria actual = topologia.get();
        if (actual == null) {
            throw new IllegalStateException("la topologia aun no se ha cargado");
        }
        return actual;
    }
}
