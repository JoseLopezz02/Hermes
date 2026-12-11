package com.github.joselopezz02.gateway.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class EnvironmentUtil {

    private final String appDomain;

    public EnvironmentUtil(@Value("${app.domain}") String appDomain) {
        this.appDomain = appDomain;
    }


    // temp name for the domain so allow to distinguish dev and prod
    public boolean isProduction() {
        return appDomain != null && appDomain.contains("https://payment-gateway.es");
    }

    public boolean isDevelopment() {
        return appDomain != null && (appDomain.contains("localhost") || appDomain.contains("127.0.0.1"));
    }

    public String getAppDomain() {
        return appDomain;
    }

}
