package com.signatory.common;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Lightweight, tenant-isolated in-memory TTL cache to eliminate redundant remote DB round-trips
 * for expensive aggregations (Dashboard, Analytics) and directory dropdowns.
 * Automatically evicted per-company whenever workspace data is mutated.
 */
@Service
public class WorkspaceCacheService {

    private static final int MAX_ENTRIES = 5_000;

    private final ConcurrentHashMap<String, CacheEntry> store = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public <T> T getOrCompute(UUID companyId, String namespace, long ttlMillis, Supplier<T> loader) {
        String key = companyId + ":" + namespace;
        long now = System.currentTimeMillis();

        CacheEntry existing = store.get(key);
        if (existing != null && existing.expiresAtMs > now) {
            return (T) existing.value;
        }

        T fresh = loader.get();
        if (store.size() > MAX_ENTRIES) {
            store.entrySet().removeIf(e -> e.getValue().expiresAtMs <= now);
        }
        store.put(key, new CacheEntry(fresh, now + ttlMillis));
        return fresh;
    }

    public void evictCompany(UUID companyId) {
        if (companyId == null) return;
        String prefix = companyId + ":";
        store.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public void evictNamespace(UUID companyId, String namespace) {
        if (companyId == null) return;
        store.remove(companyId + ":" + namespace);
    }

    private record CacheEntry(Object value, long expiresAtMs) {}
}
