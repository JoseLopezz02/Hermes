package com.github.joselopezz02.gateway.config.cache;


import com.github.joselopezz02.gateway.logging.LogReason;
import com.github.joselopezz02.gateway.logging.SystemLogService;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.Cache;
import org.springframework.context.annotation.Configuration;

@Configuration("GatewayCacheErrorHandler")
public class CacheErrorHandler implements org.springframework.cache.interceptor.CacheErrorHandler {

    private final SystemLogService systemLogService;

    public CacheErrorHandler(SystemLogService systemLogService) {
        this.systemLogService = systemLogService;
    }

    @Override
    public void handleCacheGetError(@NonNull RuntimeException exception, Cache cache, @NonNull Object key) {
        systemLogService.error(
                LogReason.CACHE_SERVICE_DOWN,
                CacheErrorHandler.class,
                "Cache GET failed for cache={} key={}",
                cache.getName(),
                key,
                exception
        );
    }

    @Override
    public void handleCachePutError(@NonNull RuntimeException exception, Cache cache, @NonNull Object key, @Nullable Object value) {
        systemLogService.error(
                LogReason.CACHE_SERVICE_DOWN,
                CacheErrorHandler.class,
                "Cache PUT failed for cache={} key={}",
                cache.getName(),
                key,
                exception
        );
    }

    @Override
    public void handleCacheEvictError(@NonNull RuntimeException exception, Cache cache, @NonNull Object key) {
        systemLogService.error(
                LogReason.CACHE_SERVICE_DOWN,
                CacheErrorHandler.class,
                "Cache EVICT failed for cache={} key={}",
                cache.getName(),
                key,
                exception
        );
    }

    @Override
    public void handleCacheClearError(@NonNull RuntimeException exception, Cache cache) {
        systemLogService.error(
                LogReason.CACHE_SERVICE_DOWN,
                CacheErrorHandler.class,
                "Cache CLEAR failed for cache={}",
                cache.getName(),
                exception
        );
    }
}
