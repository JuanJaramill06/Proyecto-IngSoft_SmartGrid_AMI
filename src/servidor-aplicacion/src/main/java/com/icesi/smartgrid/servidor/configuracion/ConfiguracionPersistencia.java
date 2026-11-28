package com.icesi.smartgrid.servidor.configuracion;

import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCargaHistorica;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioLecturas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioTopologia;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Conecta los repositorios de {@code nucleo/persistencia} (sin Spring) con el DataSource que
 * arma Spring Boot, igual que {@code monolito-base} (RF-13). Por ahora solo los que necesitan
 * balance y cargas (A); sesion/alarmas/eventos/usuarios (B) agregan los suyos aqui mismo
 * cuando construya esos endpoints.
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
}
