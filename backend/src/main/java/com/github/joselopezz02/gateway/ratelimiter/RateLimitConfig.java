package com.github.joselopezz02.gateway.ratelimiter;

import com.github.joselopezz02.gateway.config.i18n.MessageResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;

@Configuration
@EnableScheduling
public class RateLimitConfig implements WebMvcConfigurer {

    private final PerKeyRateLimiter limiter;
    private final Duration window;
    private final MessageResolver messageResolver;

    public RateLimitConfig(@Value("${app.rate-limit.requests}") int requests,   // 25
                           @Value("${app.rate-limit.window}") Duration window,  // 1s
                           MessageResolver messageResolver) {
        this.limiter = new PerKeyRateLimiter(requests, window);
        this.window = window;
        this.messageResolver = messageResolver;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RateLimitInterceptor(limiter, window, messageResolver))
                .addPathPatterns("/api/v1/**");
    }

    // on future possible extraction into a scheduling config file
    @Scheduled(fixedRate = 60_000)
    public void evictIdle() {
        limiter.evictIdle();
    }
}
