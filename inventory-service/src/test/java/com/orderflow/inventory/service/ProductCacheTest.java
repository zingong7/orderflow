package com.orderflow.inventory.service;

import com.orderflow.inventory.config.RedisCacheConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductCacheTest {

    @Mock
    private CacheManager cacheManager;
    @Mock
    private Cache cache;

    @InjectMocks
    private ProductCache productCache;

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void evictsImmediatelyWhenThereIsNoTransaction() {
        UUID id = UUID.randomUUID();
        when(cacheManager.getCache(RedisCacheConfig.PRODUCTS_CACHE)).thenReturn(cache);

        productCache.evictAfterCommit(List.of(id));

        verify(cache).evict(id);
    }

    @Test
    void insideATransactionEvictionIsHeldBackUntilCommit() {
        UUID id = UUID.randomUUID();
        when(cacheManager.getCache(RedisCacheConfig.PRODUCTS_CACHE)).thenReturn(cache);
        TransactionSynchronizationManager.initSynchronization();

        productCache.evictAfterCommit(List.of(id));

        // nothing dropped yet - a reader now would still see the old value, which is correct
        verify(cache, never()).evict(any());

        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);

        synchronizations.get(0).afterCommit();

        verify(cache).evict(id);
    }

    @Test
    void emptyInputIsANoOp() {
        productCache.evictAfterCommit(List.of());

        verify(cacheManager, never()).getCache(any());
    }

    @Test
    void survivesAMissingCache() {
        when(cacheManager.getCache(RedisCacheConfig.PRODUCTS_CACHE)).thenReturn(null);

        assertThatCode(() -> productCache.evictNow(List.of(UUID.randomUUID())))
                .doesNotThrowAnyException();
    }
}
