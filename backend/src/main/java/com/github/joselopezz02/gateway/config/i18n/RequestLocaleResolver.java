package com.github.joselopezz02.gateway.config.i18n;

import java.util.List;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;


public class RequestLocaleResolver extends AcceptHeaderLocaleResolver {

    private static final String LOCALE_ATTRIBUTE = RequestLocaleResolver.class.getName() + ".LOCALE";

    private final List<Locale> supportedLocales;

    public RequestLocaleResolver(List<Locale> supportedLocales) {
        this.supportedLocales = supportedLocales;

        setSupportedLocales(supportedLocales);
        setDefaultLocale(Locale.ENGLISH);
    }

    @Override
    public @NonNull Locale resolveLocale(@NonNull HttpServletRequest request) {
        if (request.getAttribute(LOCALE_ATTRIBUTE) instanceof Locale requested) {
            return requested;
        }
        return super.resolveLocale(request);
    }

    @Override
    public void setLocale(@NonNull HttpServletRequest request,
                          @Nullable HttpServletResponse response,
                          @Nullable Locale locale) {
        Locale supported = locale == null ? null : supportedLocales.stream()
                .filter(candidate -> candidate.getLanguage().equals(locale.getLanguage()))
                .findFirst()
                .orElse(null);

        if (supported != null) {
            request.setAttribute(LOCALE_ATTRIBUTE, supported);
        }
    }
}
