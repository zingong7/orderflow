package com.orderflow.order.service;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.StockRejectedEvent;
import com.orderflow.common.event.StockReservedEvent;
import com.orderflow.common.event.Topics;
import com.orderflow.common.json.EventJson;
import com.orderflow.order.domain.Order;
import com.orderflow.order.domain.OrderItem;
import com.orderflow.order.domain.OrderStatus;
import com.orderflow.order.domain.OutboxEvent;
import com.orderflow.order.domain.ProcessedEvent;
import com.orderflow.order.repository.OrderRepository;
import com.orderflow.order.repository.OutboxEventRepository;
import com.orderflow.order.repository.ProcessedEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orders;
    @Mock
    private OutboxEventRepository outbox;
    @Mock
    private ProcessedEventRepository processedEvents;

    @InjectMocks
    private OrderService orderService;

    private static OrderItem item(UUID productId, int quantity, String price) {
        return new OrderItem(productId, quantity, new BigDecimal(price));
    }

    @Test
    void placingAnOrderWritesOrderAndOutboxTogether() {
        UUID productId = UUID.randomUUID();

        Order order = orderService.placeOrder("cust-1", List.of(item(productId, 2, "10.00")));

        verify(orders).save(order);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(captor.capture());

        OutboxEvent written = captor.getValue();
        assertThat(written.getTopic()).isEqualTo(Topics.ORDER_CREATED);
        assertThat(written.getAggregateId()).isEqualTo(order.getId().toString());
        assertThat(written.getPublishedAt()).isNull();

        OrderCreatedEvent event = EventJson.read(written.getPayload(), OrderCreatedEvent.class);
        assertThat(event.orderId()).isEqualTo(order.getId());
        assertThat(event.customerId()).isEqualTo("cust-1");
        assertThat(event.totalAmount()).isEqualByComparingTo("20.00");
        assertThat(event.lines()).singleElement().satisfies(line -> {
            assertThat(line.productId()).isEqualTo(productId);
            assertThat(line.quantity()).isEqualTo(2);
            assertThat(line.unitPrice()).isEqualByComparingTo("10.00");
        });
    }

    @Test
    void reservationConfirmsThePendingOrder() {
        Order order = Order.create("cust-1", List.of(item(UUID.randomUUID(), 1, "5.00")));
        when(processedEvents.existsById(any())).thenReturn(false);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        orderService.applyStockReserved(reserved(order.getId()));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(processedEvents).save(any(ProcessedEvent.class));
    }

    @Test
    void rejectionRecordsTheReason() {
        Order order = Order.create("cust-1", List.of(item(UUID.randomUUID(), 1, "5.00")));
        when(processedEvents.existsById(any())).thenReturn(false);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        orderService.applyStockRejected(rejected(order.getId(), "insufficient stock"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(order.getRejectionReason()).isEqualTo("insufficient stock");
    }

    @Test
    void replayingAnEventChangesNothing() {
        when(processedEvents.existsById(any())).thenReturn(true);

        orderService.applyStockReserved(reserved(UUID.randomUUID()));
        orderService.applyStockRejected(rejected(UUID.randomUUID(), "nope"));

        verify(orders, never()).findById(any());
        verify(processedEvents, never()).save(any());
    }

    @Test
    void aSecondReplyForASettledOrderIsIgnored() {
        Order order = Order.create("cust-1", List.of(item(UUID.randomUUID(), 1, "5.00")));
        order.confirm();
        when(processedEvents.existsById(any())).thenReturn(false);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        orderService.applyStockRejected(rejected(order.getId(), "too late"));

        // still confirmed, and the duplicate is recorded so it never runs again
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(processedEvents).save(any(ProcessedEvent.class));
    }

    @Test
    void repliesForUnknownOrdersAreSwallowed() {
        UUID unknown = UUID.randomUUID();
        when(processedEvents.existsById(any())).thenReturn(false);
        when(orders.findById(unknown)).thenReturn(Optional.empty());

        orderService.applyStockReserved(reserved(unknown));
        orderService.applyStockRejected(rejected(unknown, "gone"));

        verify(processedEvents, org.mockito.Mockito.times(2)).save(any(ProcessedEvent.class));
    }

    @Test
    void lookupByIdSurfacesMissingOrders() {
        UUID id = UUID.randomUUID();
        when(orders.findByIdWithItems(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrder(id))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    void lookupByIdReturnsTheOrder() {
        Order order = Order.create("cust-1", List.of(item(UUID.randomUUID(), 1, "5.00")));
        when(orders.findByIdWithItems(order.getId())).thenReturn(Optional.of(order));

        assertThat(orderService.getOrder(order.getId())).isSameAs(order);
    }

    @Test
    void listsOrdersForACustomer() {
        Order order = Order.create("cust-9", List.of(item(UUID.randomUUID(), 1, "5.00")));
        when(orders.findByCustomerId("cust-9")).thenReturn(List.of(order));

        assertThat(orderService.getOrdersForCustomer("cust-9")).containsExactly(order);
    }

    private static StockReservedEvent reserved(UUID orderId) {
        return new StockReservedEvent(UUID.randomUUID(), orderId, UUID.randomUUID(), Instant.now());
    }

    private static StockRejectedEvent rejected(UUID orderId, String reason) {
        return new StockRejectedEvent(UUID.randomUUID(), orderId, reason, List.of(), Instant.now());
    }
}
