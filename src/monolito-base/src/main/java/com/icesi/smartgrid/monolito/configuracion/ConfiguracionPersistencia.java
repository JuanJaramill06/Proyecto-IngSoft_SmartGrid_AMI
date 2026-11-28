package com.icesi.smartgrid.monolito.configuracion;

import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEventos;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Conecta los repositorios de {@code nucleo/persistencia} (sin Spring) con el DataSource
 * que arma Spring Boot. Todos comparten el mismo {@link EjecutorSql}, asi una
 * {@code enTransaccion(...)} abarca lectura, evento, estado y alarma (RF-10).
 */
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
    public RepositorioEventos repositorioEventos(EjecutorSql sql) {
        return new RepositorioEventos(sql);
    }

    @Bean
    public RepositorioAlarmas repositorioAlarmas(EjecutorSql sql) {
        return new RepositorioAlarmas(sql);
    }

    @Bean
    public RepositorioEstadoRed repositorioEstadoRed(EjecutorSql sql) {
        return new RepositorioEstadoRed(sql);
    }

    @Bean
    public RepositorioTopologia repositorioTopologia(EjecutorSql sql) {
        return new RepositorioTopologia(sql);
    }

    @Bean
    public RepositorioCatalogo repositorioCatalogo(EjecutorSql sql) {
        return new RepositorioCatalogo(sql);
    }

    @Bean
    public RepositorioUsuarios repositorioUsuarios(EjecutorSql sql) {
        return new RepositorioUsuarios(sql);
    }

    @Bean
    public RepositorioBalance repositorioBalance(EjecutorSql sql) {
        return new RepositorioBalance(sql);
    }
}
