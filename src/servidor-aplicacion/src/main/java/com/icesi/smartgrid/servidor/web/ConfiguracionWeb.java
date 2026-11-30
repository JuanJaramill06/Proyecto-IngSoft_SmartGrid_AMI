package com.icesi.smartgrid.servidor.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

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
