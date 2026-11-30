package com.icesi.smartgrid.nucleo.persistencia;

public final class RepositorioRelacional {

    public final RepositorioAlarmas alarmas;
    public final RepositorioBalance balance;
    public final RepositorioCargaHistorica cargaHistorica;
    public final RepositorioCatalogo catalogo;
    public final RepositorioEstadoRed estadoRed;
    public final RepositorioEventos eventos;
    public final RepositorioTopologia topologia;
    public final RepositorioUsuarios usuarios;

    public RepositorioRelacional(EjecutorSql sql) {
        this.alarmas = new RepositorioAlarmas(sql);
        this.balance = new RepositorioBalance(sql);
        this.cargaHistorica = new RepositorioCargaHistorica(sql);
        this.catalogo = new RepositorioCatalogo(sql);
        this.estadoRed = new RepositorioEstadoRed(sql);
        this.eventos = new RepositorioEventos(sql);
        this.topologia = new RepositorioTopologia(sql);
        this.usuarios = new RepositorioUsuarios(sql);
    }
}
