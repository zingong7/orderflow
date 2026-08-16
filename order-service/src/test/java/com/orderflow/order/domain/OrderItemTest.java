package com.orderflow.order.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrderItemTest {

    @Test
    void lineTotalMultipliesPriceByQuantity() {
        OrderItem item = new OrderItem(UUID.randomUUID(), 4, new BigDecimal("2.25"));

        assertThat(item.lineTotal()).isEqualByComparingTo("9.00");
        assertThat(item.getId()).isNotNull();
    }
}
