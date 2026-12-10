package com.github.joselopezz02.gateway.config;

import com.github.joselopezz02.gateway.util.Debug;
import com.github.joselopezz02.gateway.util.EnvironmentUtil;
import com.github.joselopezz02.gateway.util.query.QueryUtil;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


import jakarta.annotation.PostConstruct;

import javax.sql.DataSource;

/**
 * Enables {@link Debug} dump-and-die only in development (per {@link EnvironmentUtil}). In any
 * other environment {@code Debug.dd()/d()} stay no-ops, so a forgotten debug call can never leak
 * data in production.
 */
@Configuration
public class DebugConfigurer {

    private final EnvironmentUtil environmentUtil;

    public DebugConfigurer(EnvironmentUtil environmentUtil) {
        this.environmentUtil = environmentUtil;
    }

    @PostConstruct
    void wireDebugFlag() {
        Debug.setEnabled(environmentUtil.isDevelopment());
        QueryUtil.setEnabled(environmentUtil.isDevelopment());
    }

    /*@Bean
    static BeanPostProcessor queryTracer(ObjectProvider<EnvironmentUtil> env) {

        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(@NonNull Object bean,
                                                         @NonNull String beanName) throws BeansException {

                if(bean instanceof DataSource ds &&
                    env.getObject().isDevelopment()){

                    return new //here add the inspector or DBUtil or whatever library you did create
                    to handle connection and statement into the DB
                }


                return bean;
            }
        }
    } */
}

