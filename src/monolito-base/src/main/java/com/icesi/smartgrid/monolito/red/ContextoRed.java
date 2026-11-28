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

/**
 * Topologia y catalogo de eventos en memoria, con el {@link Validador} armado sobre ellos.
 *
 * <ul>
 *   <li>RF-01b: se leen de la base una vez y cada datagrama se valida y enriquece sin
 *       consultar la base.</li>
 *   <li>RF-33: {@link #recargarCatalogo()} aplica un cambio del catalogo sin reiniciar.</li>
 *   <li>Si la base no esta disponible al arrancar, el servicio arranca igual y queda
 *       "no listo": {@code /salud} responde 503 y reintenta cargar en cada consulta.</li>
 * </ul>
 *
 * <p>El estado se cambia de una sola vez ({@link AtomicReference}): un datagrama nunca ve
 * la topologia nueva con el catalogo viejo a medias.</p>
 */
@Component
public class ContextoRed {

    private static final Logger LOG = LoggerFactory.getLogger(ContextoRed.class);

    /** Foto consistente de lo cargado. */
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

    /** @return {@code true} si quedo cargado (ya lo estaba o se pudo cargar ahora) */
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

    /** Relee topologia y catalogo (p. ej. despues de cargar el listado de red). */
    public void recargarTodo() {
        TopologiaEnMemoria topologia = repositorioTopologia.cargar();
        CatalogoEventos catalogo = repositorioCatalogo.cargar();
        estado.set(new Estado(topologia, catalogo, new Validador(topologia, catalogo)));
        LOG.info("red cargada: {} circuitos, {} transformadores, {} medidores, {} codigos de evento activos",
                topologia.totalCircuitos(), topologia.totalTransformadores(), topologia.totalMedidores(),
                catalogo.eventosActivos().size());
    }

    /** RF-33: un cambio del catalogo se aplica sin reiniciar. */
    public void recargarCatalogo() {
        Estado actual = exigir();
        CatalogoEventos catalogo = repositorioCatalogo.cargar();
        estado.set(new Estado(actual.topologia(), catalogo, new Validador(actual.topologia(), catalogo)));
    }

    public Optional<Estado> actual() {
        return Optional.ofNullable(estado.get());
    }

    /** Para el flujo de ingesta: falla si el servicio todavia no esta listo. */
    public Estado exigir() {
        Estado actual = estado.get();
        if (actual == null) {
            throw new IllegalStateException("la topologia y el catalogo aun no se han cargado");
        }
        return actual;
    }
}
