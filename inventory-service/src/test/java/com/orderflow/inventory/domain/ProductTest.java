package com.orderflow.inventory.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductTest {

    private static Product widget(int available) {
        return new Product("SKU-1", "Widget", new BigDecimal("10.00"), available);
    }

    @Test
    void newProductStartsWithNothingReserved() {
        Product product = widget(5);

        assertThat(product.getId()).isNotNull();
        assertThat(product.getAvailableQuantity()).isEqualTo(5);
        assertThat(product.getReservedQuantity()).isZero();
        assertThat(product.getCreatedAt()).isNotNull();
    }

    @Test
    void canSatisfyTracksAvailableStock() {
        Product product = widget(5);

        assertThat(product.canSatisfy(5)).isTrue();
        assertThat(product.canSatisfy(6)).isFalse();
    }

    @Test
    void reserveMovesStockFromAvailableToReserved() {
        Product product = widget(5);

        product.reserve(2);

        assertThat(product.getAvailableQuantity()).isEqualTo(3);
        assertThat(product.getReservedQuantity()).isEqualTo(2);
    }

    @Test
    void reserveRefusesToOversell() {
        Product product = widget(1);

        assertThatThrownBy(() -> product.reserve(2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot reserve 2");

        assertThat(product.getAvailableQuantity()).isEqualTo(1);
        assertThat(product.getReservedQuantity()).isZero();
    }

    @Test
    void releasePutsStockBack() {
        Product product = widget(5);
        product.reserve(3);

        product.release(3);

        assertThat(product.getAvailableQuantity()).isEqualTo(5);
        assertThat(product.getReservedQuantity()).isZero();
    }

    @Test
    void restockOnlyRaisesAvailable() {
        Product product = widget(5);
        product.reserve(2);

        product.restock(10);

        assertThat(product.getAvailableQuantity()).isEqualTo(13);
        assertThat(product.getReservedQuantity()).isEqualTo(2);
    }
}
