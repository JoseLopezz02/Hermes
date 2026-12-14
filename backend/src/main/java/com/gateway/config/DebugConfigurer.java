package com.gateway.config;

import com.gateway.util.Debug;
import com.gateway.util.EnvironmentUtil;
import com.gateway.util.query.QueryUtil;
import org.springframework.context.annotation.Configuration;


import jakarta.annotation.PostConstruct;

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

