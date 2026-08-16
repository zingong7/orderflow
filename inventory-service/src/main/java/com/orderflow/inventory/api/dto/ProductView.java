package com.orderflow.inventory.api.dto;

import com.orderflow.inventory.domain.Product;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What the catalogue endpoints return, and what gets cached in Redis. Kept
 * separate from the entity so nothing Hibernate-managed ends up serialized.
 */
public record ProductView(
        UUID id,
        String sku,
        String name,
        BigDecimal price,
        int availableQuantity,
        int reservedQuantity) {

    public static ProductView from(Product product) {
        return new ProductView(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getPrice(),
                product.getAvailableQuantity(),
                product.getReservedQuantity());
    }
}
