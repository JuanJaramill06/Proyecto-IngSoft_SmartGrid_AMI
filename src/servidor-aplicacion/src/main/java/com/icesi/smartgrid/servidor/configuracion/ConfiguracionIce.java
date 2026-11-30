package com.icesi.smartgrid.servidor.configuracion;

import com.icesi.smartgrid.distribuido.contrato.ServicioAnaliticaPrx;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.Util;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ConfiguracionIce {

    @Bean(destroyMethod = "destroy")
    public Communicator comunicadorIce(@Value("${smartgrid.ice.locator}") String locator) {
        InitializationData datos = new InitializationData();
        datos.properties = Util.createProperties();
        datos.properties.setProperty("Ice.Default.Locator", locator);
        return Util.initialize(datos);
    }

    @Bean
    public ServicioAnaliticaPrx maestroAnalitica(Communicator ice, @Value("${smartgrid.ice.maestro}") String identidad) {
        return ServicioAnaliticaPrx.uncheckedCast(ice.stringToProxy(identidad));
    }
}
