package com.orderflow.inventory;

import com.orderflow.inventory.api.dto.CreateProductRequest;
import com.orderflow.inventory.api.dto.ProductView;
import com.orderflow.inventory.api.dto.RestockRequest;
import com.orderflow.inventory.config.RedisCacheConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the cache-aside path end to end against a real Redis: a read populates
 * it, and a stock change drops the key rather than leaving a stale count behind.
 */
class ProductCacheIT extends AbstractInventoryIT {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private StringRedisTemplate redis;

    private static String cacheKey(UUID productId) {
        return RedisCacheConfig.PRODUCTS_CACHE + "::" + productId;
    }

    private ProductView createProduct(String sku, int quantity) {
        return rest.postForEntity(
                "/api/products",
                new CreateProductRequest(sku, "Widget " + sku, new BigDecimal("10.00"), quantity),
                ProductView.class).getBody();
    }

    @Test
    void firstReadPopulatesRedisAndTheSecondIsServedFromIt() {
        ProductView created = createProduct("IT-CACHE-1", 5);
        assertThat(redis.hasKey(cacheKey(created.id()))).isFalse();

        ResponseEntity<ProductView> first =
                rest.getForEntity("/api/products/{id}", ProductView.class, created.id());
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(redis.hasKey(cacheKey(created.id()))).isTrue();

        ResponseEntity<ProductView> second =
                rest.getForEntity("/api/products/{id}", ProductView.class, created.id());
        assertThat(second.getBody()).isEqualTo(first.getBody());
    }

    @Test
    void restockingEvictsTheCachedCopy() {
        ProductView created = createProduct("IT-CACHE-2", 5);
        rest.getForEntity("/api/products/{id}", ProductView.class, created.id());
        assertThat(redis.hasKey(cacheKey(created.id()))).isTrue();

        rest.postForEntity("/api/products/{id}/restock", new RestockRequest(10),
                ProductView.class, created.id());

        assertThat(redis.hasKey(cacheKey(created.id()))).isFalse();

        ResponseEntity<ProductView> refreshed =
                rest.getForEntity("/api/products/{id}", ProductView.class, created.id());
        assertThat(refreshed.getBody().availableQuantity()).isEqualTo(15);
    }

    @Test
    void a404IsNotCached() {
        UUID missing = UUID.randomUUID();

        ResponseEntity<String> response =
                rest.getForEntity("/api/products/{id}", String.class, missing);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(redis.hasKey(cacheKey(missing))).isFalse();
    }
}
