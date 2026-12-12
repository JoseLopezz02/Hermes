package com.github.joselopezz02.gateway.ratelimiter;

import com.github.joselopezz02.gateway.config.i18n.MessageResolver;
import com.github.joselopezz02.gateway.config.security.AuthenticatedMerchant;
import com.github.joselopezz02.gateway.exception.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.util.Objects;

public class RateLimitInterceptor implements HandlerInterceptor {

    private final KeyedRateLimiter limiter;
    private final Duration window;
    private final MessageResolver messageResolver;

    public RateLimitInterceptor(KeyedRateLimiter limiter, Duration window, MessageResolver messageResolver) {
        this.limiter = limiter;
        this.window = window;
        this.messageResolver = messageResolver;
    }


    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {

        var authentication = Objects.requireNonNull(SecurityContextHolder.getContext().getAuthentication());

        // take record already stored from filter of authentication
        // will throw a null pointer but the client could make more transactions, until Spring Security will return 401
        var merchant = (AuthenticatedMerchant) Objects.requireNonNull(authentication.getPrincipal());


        if (!limiter.tryAcquire(merchant.id().toString())) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(window.toSeconds()));
            throw new TooManyRequestsException(messageResolver.getMessage("error.too.many.requests"));
        }

        return true;
    }
}
