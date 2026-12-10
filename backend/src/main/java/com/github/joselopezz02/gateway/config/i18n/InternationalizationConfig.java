package com.github.joselopezz02.gateway.config.i18n;


import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.web.servlet.LocaleResolver;

@Configuration
public class InternationalizationConfig {

    public static final List<Locale> SUPPORTED_LOCALES = List.of(Locale.ENGLISH, Locale.of("es"));

    @Bean
    public LocaleResolver localeResolver() {
        return new RequestLocaleResolver(SUPPORTED_LOCALES);
    }

    @Bean
    public MessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        return source;
    }
}
