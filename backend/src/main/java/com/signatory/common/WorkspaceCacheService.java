package com.signatory.common;

import com.github.benmanes.caffeine.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tenant-isolated cache coordinator backed by Spring Cache + Caffeine.
 * Keeps legacy manual getOrCompute call sites and @Cacheable annotations unified under one
 * Caffeine CacheManager so evictCompany() invalidates all cached entries cleanly.
 */
@Service
public class WorkspaceCacheService {

    private final CacheManager cacheManager;

    public WorkspaceCacheService(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrCompute(UUID companyId, String namespace, long ttlMillis, Supplier<T> loader) {
        org.springframework.cache.Cache cache = cacheManager.getCache(resolveCacheName(namespace));
        if (cache == null) {
            return loader.get();
        }
        String key = companyId + ":" + namespace;
        org.springframework.cache.Cache.ValueWrapper wrapper = cache.get(key);
        if (wrapper != null) {
            return (T) wrapper.get();
        }
        T fresh = loader.get();
        cache.put(key, fresh);
        return fresh;
    }

    public void evictCompany(UUID companyId) {
        if (companyId == null) return;
        String prefix = companyId.toString();
        for (String name : cacheManager.getCacheNames()) {
            org.springframework.cache.Cache cache = cacheManager.getCache(name);
            if (cache instanceof CaffeineCache caffeineCache) {
                Cache<Object, Object> nativeCache = caffeineCache.getNativeCache();
                nativeCache.asMap().keySet().removeIf(k -> k != null && k.toString().startsWith(prefix));
            } else if (cache != null) {
                cache.clear();
            }
        }
    }

    public void evictNamespace(UUID companyId, String namespace) {
        if (companyId == null) return;
        org.springframework.cache.Cache cache = cacheManager.getCache(resolveCacheName(namespace));
        if (cache != null) {
            cache.evict(companyId + ":" + namespace);
        }
    }

    private String resolveCacheName(String namespace) {
        return switch (namespace) {
            case "dashboard" -> "dashboardSummary";
            case "analytics" -> "analyticsReports";
            case "risk_dashboard" -> "riskDashboard";
            case "contract_detail" -> "contractDetails";
            default -> "workspaceDirectory";
        };
    }
}
