package com.icesi.smartgrid.monolito.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registra el {@link ProxyProteccionApi} (13 S1) en todas las rutas; el decide cuales exigen sesion. */
@Configuration
public class ConfiguracionWeb implements WebMvcConfigurer {

    private final ProxyProteccionApi proxy;

    public ConfiguracionWeb(ProxyProteccionApi proxy) {
        this.proxy = proxy;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(proxy);
    }
}
