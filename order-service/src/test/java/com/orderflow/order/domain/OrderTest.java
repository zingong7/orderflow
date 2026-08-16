package com.orderflow.order.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    private static OrderItem item(int quantity, String unitPrice) {
        return new OrderItem(UUID.randomUUID(), quantity, new BigDecimal(unitPrice));
    }

    @Test
    void totalsEveryLine() {
        Order order = Order.create("cust-1", List.of(item(2, "10.50"), item(3, "1.00")));

        assertThat(order.getTotalAmount()).isEqualByComparingTo("24.00");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getItems()).hasSize(2);
        assertThat(order.getItems()).allSatisfy(i -> assertThat(i.getOrder()).isSameAs(order));
    }

    @Test
    void startsPendingWithTimestamps() {
        Order order = Order.create("cust-1", List.of(item(1, "5.00")));

        assertThat(order.getId()).isNotNull();
        assertThat(order.getCreatedAt()).isNotNull();
        assertThat(order.getUpdatedAt()).isEqualTo(order.getCreatedAt());
    }

    @Test
    void confirmMovesToConfirmed() {
        Order order = Order.create("cust-1", List.of(item(1, "5.00")));

        order.confirm();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getRejectionReason()).isNull();
    }

    @Test
    void rejectRecordsTheReason() {
        Order order = Order.create("cust-1", List.of(item(1, "5.00")));

        order.reject("insufficient stock");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(order.getRejectionReason()).isEqualTo("insufficient stock");
    }

    @Test
    void willNotTransitionTwice() {
        Order order = Order.create("cust-1", List.of(item(1, "5.00")));
        order.confirm();

        assertThatThrownBy(order::confirm)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already CONFIRMED");

        assertThatThrownBy(() -> order.reject("too late"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void emptyOrderTotalsZero() {
        Order order = Order.create("cust-1", List.of());

        assertThat(order.getTotalAmount()).isEqualByComparingTo("0");
    }
}
