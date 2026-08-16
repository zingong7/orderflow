package com.orderflow.inventory.service;

import com.orderflow.inventory.api.dto.ProductView;
import com.orderflow.inventory.config.RedisCacheConfig;
import com.orderflow.inventory.domain.Product;
import com.orderflow.inventory.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository products;
    private final ProductCache productCache;

    /**
     * Cache-aside on the hot path. Product reads dominate traffic and the catalogue
     * changes far less often than it is read, so a short TTL plus explicit eviction
     * on every stock change keeps this both fast and correct.
     */
    @Cacheable(cacheNames = RedisCacheConfig.PRODUCTS_CACHE, key = "#id")
    @Transactional(readOnly = true)
    public ProductView getProduct(UUID id) {
        return products.findById(id)
                .map(ProductView::from)
                .orElseThrow(() -> new ProductNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<ProductView> listProducts() {
        return products.findAll().stream().map(ProductView::from).toList();
    }

    @Transactional
    public ProductView createProduct(String sku, String name, BigDecimal price, int quantity) {
        if (products.existsBySku(sku)) {
            throw new DuplicateSkuException(sku);
        }
        Product product = products.save(new Product(sku, name, price, quantity));
        log.info("created product {} ({}) with {} units", product.getId(), sku, quantity);
        return ProductView.from(product);
    }

    @Transactional
    public ProductView restock(UUID id, int quantity) {
        Product product = products.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
        product.restock(quantity);
        productCache.evictAfterCommit(List.of(id));
        log.info("restocked product {} by {} to {}", id, quantity, product.getAvailableQuantity());
        return ProductView.from(product);
    }
}
