package com.orderflow.inventory.service;

import com.orderflow.inventory.config.RedisCacheConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ProductCache {

    private final CacheManager cacheManager;

    /**
     * Eviction is deferred to after commit. Dropping the key while the write
     * transaction is still open leaves a window where a concurrent reader can
     * repopulate Redis from the pre-commit snapshot and pin stale stock counts
     * there for the whole TTL.
     */
    public void evictAfterCommit(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            evictNow(productIds);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evictNow(productIds);
            }
        });
    }

    public void evictNow(Collection<UUID> productIds) {
        Cache cache = cacheManager.getCache(RedisCacheConfig.PRODUCTS_CACHE);
        if (cache == null) {
            return;
        }
        productIds.forEach(cache::evict);
    }
}
