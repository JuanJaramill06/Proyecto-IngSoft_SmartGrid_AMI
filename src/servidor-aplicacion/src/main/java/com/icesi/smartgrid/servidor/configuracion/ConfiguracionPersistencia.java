package com.icesi.smartgrid.servidor.configuracion;

import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCargaHistorica;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioRelacional;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
public class ConfiguracionPersistencia {

    @Bean
    public EjecutorSql ejecutorSql(DataSource fuente) {
        return new EjecutorSql(fuente);
    }

    @Bean
    public RepositorioLecturas repositorioLecturas(EjecutorSql sql) {
        return new RepositorioLecturas(sql);
    }

    @Bean
    public RepositorioTopologia repositorioTopologia(EjecutorSql sql) {
        return new RepositorioTopologia(sql);
    }

    @Bean
    public RepositorioBalance repositorioBalance(EjecutorSql sql) {
        return new RepositorioBalance(sql);
    }

    @Bean
    public RepositorioCargaHistorica repositorioCargaHistorica(EjecutorSql sql) {
        return new RepositorioCargaHistorica(sql);
    }

    @Bean
    public RepositorioUsuarios repositorioUsuarios(EjecutorSql sql) {
        return new RepositorioUsuarios(sql);
    }

    @Bean
    public RepositorioAlarmas repositorioAlarmas(EjecutorSql sql) {
        return new RepositorioAlarmas(sql);
    }

    @Bean
    public RepositorioCatalogo repositorioCatalogo(EjecutorSql sql) {
        return new RepositorioCatalogo(sql);
    }

    @Bean
    public RepositorioEstadoRed repositorioEstadoRed(EjecutorSql sql) {
        return new RepositorioEstadoRed(sql);
    }

    @Bean
    public RepositorioRelacional repositorioRelacional(EjecutorSql sql) {
        return new RepositorioRelacional(sql);
    }
}
