package com.github.joselopezz02.gateway.config.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@ConfigurationProperties(prefix = "app.cache.ttls")
public class CacheTtlProperties {

    private Duration defaultTtl = Duration.ofMinutes(10);
    private ConcurrentHashMap<String, Duration> entries = new ConcurrentHashMap<>();

    public Duration getDefaultTtl() {
        return defaultTtl;
    }

    public void setDefaultTtl(Duration defaultTtl) {
        this.defaultTtl = defaultTtl;
    }

    public Map<String, Duration> getEntries() {
        return entries;
    }

    public void setEntries(ConcurrentHashMap<String, Duration> entries) {
        this.entries = entries;
    }
}