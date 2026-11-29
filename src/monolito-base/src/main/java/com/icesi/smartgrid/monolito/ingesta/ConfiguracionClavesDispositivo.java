package com.icesi.smartgrid.monolito.ingesta;

import com.icesi.smartgrid.nucleo.dominio.ClavesDispositivo;
import com.icesi.smartgrid.nucleo.dominio.TipoDispositivo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.EnumMap;
import java.util.Map;

/** Lee las claves de dispositivo de las mismas variables de entorno que el distribuido (RF-13). */
@Configuration
public class ConfiguracionClavesDispositivo {

    @Bean
    public ClavesDispositivo clavesDispositivo(
            @Value("${SMARTGRID_CLAVE_MEDIDORES:}") String medidores,
            @Value("${SMARTGRID_CLAVE_MACROS:}") String macros,
            @Value("${SMARTGRID_CLAVE_TERMINALES:}") String terminales,
            @Value("${SMARTGRID_CLAVE_CUADRILLAS:}") String cuadrillas) {
        Map<TipoDispositivo, String> porTipo = new EnumMap<>(TipoDispositivo.class);
        porTipo.put(TipoDispositivo.SMART_METER, medidores);
        porTipo.put(TipoDispositivo.MACROMEDIDOR, macros);
        porTipo.put(TipoDispositivo.TERMINAL_CAMPO, terminales);
        return new ClavesDispositivo(porTipo, cuadrillas);
    }
}
