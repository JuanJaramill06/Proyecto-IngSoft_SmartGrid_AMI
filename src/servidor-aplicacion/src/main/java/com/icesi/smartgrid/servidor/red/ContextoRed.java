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

/**
 * Topologia en memoria del lado distribuido (equivalente al {@code ContextoRed} del monolito,
 * RF-13): el balance y la consolidacion por circuito la necesitan sin volver a consultar la
 * base por cada transformador. Si la base no esta disponible al arrancar, el servicio arranca
 * igual y {@code /salud} reintenta cargar en cada consulta.
 */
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

    /** @return {@code true} si quedo cargada (ya lo estaba o se pudo cargar ahora) */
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

    /** {@code POST /api/admin/carga/listado-red}: relee la topologia despues de cargarla. */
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
