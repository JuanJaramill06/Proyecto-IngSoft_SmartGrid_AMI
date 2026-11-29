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

    /** CRUD de usuarios/roles/permisos/asignaciones (08 P1). */
    @Bean
    public RepositorioUsuarios repositorioUsuarios(EjecutorSql sql) {
        return new RepositorioUsuarios(sql);
    }

    /** Alarmas (08 P0, RF-11): el consumidor-datagramas las persiste, este bean las consulta. */
    @Bean
    public RepositorioAlarmas repositorioAlarmas(EjecutorSql sql) {
        return new RepositorioAlarmas(sql);
    }

    /** Catalogo de eventos administrable (08 P0, RF-33). */
    @Bean
    public RepositorioCatalogo repositorioCatalogo(EjecutorSql sql) {
        return new RepositorioCatalogo(sql);
    }

    /** Estado de la red para el panel por zona y el mapa (08 P1, RF-35b/RF-32). */
    @Bean
    public RepositorioEstadoRed repositorioEstadoRed(EjecutorSql sql) {
        return new RepositorioEstadoRed(sql);
    }

    /** Componente {@code repositorio-relacional} del Deployment.pdf: agrupa alarmas, balance,
     * carga historica, catalogo, estado de red, eventos, topologia y usuarios bajo un solo
     * nombre, sin reemplazar los beans especificos de arriba que ya usan balance/carga. */
    @Bean
    public RepositorioRelacional repositorioRelacional(EjecutorSql sql) {
        return new RepositorioRelacional(sql);
    }
}
