package com.icesi.smartgrid.distribuido.ingesta;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Validador;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public class CargadorRed implements Supplier<ServicioIngestaReal.Red> {

    private final RepositorioTopologia topologia;
    private final RepositorioCatalogo catalogo;
    private final AtomicReference<ServicioIngestaReal.Red> actual = new AtomicReference<>();

    public CargadorRed(RepositorioTopologia topologia, RepositorioCatalogo catalogo) {
        this.topologia = topologia;
        this.catalogo = catalogo;
    }

    public ServicioIngestaReal.Red recargar() {
        TopologiaEnMemoria red = topologia.cargar();
        CatalogoEventos eventos = catalogo.cargar();
        ServicioIngestaReal.Red nueva = new ServicioIngestaReal.Red(red, new Validador(red, eventos));
        actual.set(nueva);
        return nueva;
    }

    @Override
    public ServicioIngestaReal.Red get() {
        ServicioIngestaReal.Red red = actual.get();
        if (red == null) {
            throw new IllegalStateException("la topologia aun no se ha cargado");
        }
        return red;
    }
}
