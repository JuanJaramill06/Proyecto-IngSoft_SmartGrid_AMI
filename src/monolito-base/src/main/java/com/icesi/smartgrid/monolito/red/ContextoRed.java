package com.icesi.smartgrid.monolito.red;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Validador;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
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

    public record Estado(TopologiaEnMemoria topologia, CatalogoEventos catalogo, Validador validador) {
    }

    private final RepositorioTopologia repositorioTopologia;
    private final RepositorioCatalogo repositorioCatalogo;
    private final AtomicReference<Estado> estado = new AtomicReference<>();

    public ContextoRed(RepositorioTopologia repositorioTopologia, RepositorioCatalogo repositorioCatalogo) {
        this.repositorioTopologia = repositorioTopologia;
        this.repositorioCatalogo = repositorioCatalogo;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        intentarCargar();
    }

    public boolean intentarCargar() {
        if (estado.get() != null) {
            return true;
        }
        try {
            recargarTodo();
            return true;
        } catch (RuntimeException e) {
            LOG.warn("no se pudo cargar la topologia y el catalogo; se reintenta en /salud: {}", e.getMessage());
            return false;
        }
    }

    public void recargarTodo() {
        TopologiaEnMemoria topologia = repositorioTopologia.cargar();
        CatalogoEventos catalogo = repositorioCatalogo.cargar();
        estado.set(new Estado(topologia, catalogo, new Validador(topologia, catalogo)));
        LOG.info("red cargada: {} circuitos, {} transformadores, {} medidores, {} codigos de evento activos",
                topologia.totalCircuitos(), topologia.totalTransformadores(), topologia.totalMedidores(),
                catalogo.eventosActivos().size());
    }

    public void recargarCatalogo() {
        Estado actual = exigir();
        CatalogoEventos catalogo = repositorioCatalogo.cargar();
        estado.set(new Estado(actual.topologia(), catalogo, new Validador(actual.topologia(), catalogo)));
    }

    public Optional<Estado> actual() {
        return Optional.ofNullable(estado.get());
    }

    public Estado exigir() {
        Estado actual = estado.get();
        if (actual == null) {
            throw new IllegalStateException("la topologia y el catalogo aun no se han cargado");
        }
        return actual;
    }
}
