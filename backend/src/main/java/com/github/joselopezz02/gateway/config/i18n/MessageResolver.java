package com.github.joselopezz02.gateway.config.i18n;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

@Component
public class MessageResolver {

    private final MessageSource messageSource;

    public MessageResolver(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    public String getMessage(String key, Object... obj){
        if(key == null || key.isEmpty()){
            throw new IllegalArgumentException("Invalid key"); // this message won't be translated
        }

        return messageSource.getMessage(key, obj, LocaleContextHolder.getLocale());
    }
}
