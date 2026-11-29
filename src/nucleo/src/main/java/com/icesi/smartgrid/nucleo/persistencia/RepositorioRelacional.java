package com.icesi.smartgrid.nucleo.persistencia;

/**
 * Componente {@code repositorio-relacional} del Deployment.pdf (interfaz provista
 * {@code RepositorioRelacional}): en el diagrama, el dispositivo de base de datos expone solo
 * dos componentes, {@code almacenamiento-lecturas} ({@link RepositorioLecturas}, aparte por ser
 * la tabla particionada de alto volumen) y {@code repositorio-relacional} (todo lo demas).
 *
 * <p>Agrupa, sin reimplementarlos, los repositorios ya existentes y probados por separado
 * (alarmas, balance, carga historica, catalogo, estado de red, eventos, topologia, usuarios):
 * cada uno sigue siendo su propia clase, pero queda expuesto bajo un solo componente con el
 * nombre que usa el diagrama de despliegue.</p>
 */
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
