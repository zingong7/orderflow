package com.orderflow.inventory.service;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.OrderLine;
import com.orderflow.common.event.StockRejectedEvent;
import com.orderflow.common.event.StockReservedEvent;
import com.orderflow.common.event.Topics;
import com.orderflow.common.json.EventJson;
import com.orderflow.inventory.domain.OutboxEvent;
import com.orderflow.inventory.domain.ProcessedEvent;
import com.orderflow.inventory.domain.Product;
import com.orderflow.inventory.domain.Reservation;
import com.orderflow.inventory.repository.OutboxEventRepository;
import com.orderflow.inventory.repository.ProcessedEventRepository;
import com.orderflow.inventory.repository.ProductRepository;
import com.orderflow.inventory.repository.ReservationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReservationServiceTest {

    @Mock
    private ProductRepository products;
    @Mock
    private ReservationRepository reservations;
    @Mock
    private OutboxEventRepository outbox;
    @Mock
    private ProcessedEventRepository processedEvents;
    @Mock
    private ProductCache productCache;

    @InjectMocks
    private ReservationService reservationService;

    private static Product widget(String price, int available) {
        return new Product("SKU-1", "Widget", new BigDecimal(price), available);
    }

    private static OrderCreatedEvent orderFor(UUID orderId, List<OrderLine> lines) {
        BigDecimal total = lines.stream()
                .map(l -> l.unitPrice().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrderCreatedEvent(UUID.randomUUID(), orderId, "cust-1", lines, total, Instant.now());
    }

    private OutboxEvent capturedOutbox() {
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(captor.capture());
        return captor.getValue();
    }

    private void notYetSeen(UUID orderId) {
        when(processedEvents.existsById(any())).thenReturn(false);
        when(reservations.findByOrderId(orderId)).thenReturn(Optional.empty());
    }

    @Test
    void reservesStockAndRepliesReserved() {
        UUID orderId = UUID.randomUUID();
        Product product = widget("10.00", 5);
        notYetSeen(orderId);
        when(products.lockAllById(any())).thenReturn(List.of(product));

        reservationService.handleOrderCreated(
                orderFor(orderId, List.of(new OrderLine(product.getId(), 2, new BigDecimal("10.00")))));

        assertThat(product.getAvailableQuantity()).isEqualTo(3);
        assertThat(product.getReservedQuantity()).isEqualTo(2);

        ArgumentCaptor<Reservation> reservation = ArgumentCaptor.forClass(Reservation.class);
        verify(reservations).save(reservation.capture());
        assertThat(reservation.getValue().getOrderId()).isEqualTo(orderId);
        assertThat(reservation.getValue().getItems()).hasSize(1);

        OutboxEvent written = capturedOutbox();
        assertThat(written.getTopic()).isEqualTo(Topics.STOCK_RESERVED);
        assertThat(EventJson.read(written.getPayload(), StockReservedEvent.class).orderId()).isEqualTo(orderId);

        verify(productCache).evictAfterCommit(any());
        verify(processedEvents).save(any(ProcessedEvent.class));
    }

    @Test
    void refusesWhenStockIsShort() {
        UUID orderId = UUID.randomUUID();
        Product product = widget("10.00", 1);
        notYetSeen(orderId);
        when(products.lockAllById(any())).thenReturn(List.of(product));

        reservationService.handleOrderCreated(
                orderFor(orderId, List.of(new OrderLine(product.getId(), 5, new BigDecimal("10.00")))));

        assertThat(product.getAvailableQuantity()).isEqualTo(1);
        verify(reservations, never()).save(any());
        verify(productCache, never()).evictAfterCommit(any());

        OutboxEvent written = capturedOutbox();
        assertThat(written.getTopic()).isEqualTo(Topics.STOCK_REJECTED);
        StockRejectedEvent rejected = EventJson.read(written.getPayload(), StockRejectedEvent.class);
        assertThat(rejected.reason()).isEqualTo("insufficient stock");
        assertThat(rejected.shortProductIds()).containsExactly(product.getId());
    }

    @Test
    void refusesWhenTheProductDoesNotExist() {
        UUID orderId = UUID.randomUUID();
        UUID ghost = UUID.randomUUID();
        notYetSeen(orderId);
        when(products.lockAllById(any())).thenReturn(List.of());

        reservationService.handleOrderCreated(
                orderFor(orderId, List.of(new OrderLine(ghost, 1, new BigDecimal("10.00")))));

        OutboxEvent written = capturedOutbox();
        assertThat(written.getTopic()).isEqualTo(Topics.STOCK_REJECTED);
        assertThat(EventJson.read(written.getPayload(), StockRejectedEvent.class).shortProductIds())
                .containsExactly(ghost);
    }

    @Test
    void refusesWhenTheQuotedPriceHasMoved() {
        UUID orderId = UUID.randomUUID();
        Product product = widget("12.00", 10);
        notYetSeen(orderId);
        when(products.lockAllById(any())).thenReturn(List.of(product));

        // customer checked out at the old price
        reservationService.handleOrderCreated(
                orderFor(orderId, List.of(new OrderLine(product.getId(), 1, new BigDecimal("10.00")))));

        assertThat(product.getAvailableQuantity()).isEqualTo(10);
        verify(reservations, never()).save(any());

        StockRejectedEvent rejected = EventJson.read(capturedOutbox().getPayload(), StockRejectedEvent.class);
        assertThat(rejected.reason()).isEqualTo("quoted price no longer matches catalogue");
        assertThat(rejected.shortProductIds()).containsExactly(product.getId());
    }

    @Test
    void sumsRepeatedLinesForTheSameProduct() {
        UUID orderId = UUID.randomUUID();
        Product product = widget("10.00", 5);
        notYetSeen(orderId);
        when(products.lockAllById(any())).thenReturn(List.of(product));

        reservationService.handleOrderCreated(orderFor(orderId, List.of(
                new OrderLine(product.getId(), 2, new BigDecimal("10.00")),
                new OrderLine(product.getId(), 2, new BigDecimal("10.00")))));

        assertThat(product.getReservedQuantity()).isEqualTo(4);
        assertThat(product.getAvailableQuantity()).isEqualTo(1);
    }

    @Test
    void repeatedLinesAreCheckedAgainstTheCombinedTotal() {
        UUID orderId = UUID.randomUUID();
        Product product = widget("10.00", 3);
        notYetSeen(orderId);
        when(products.lockAllById(any())).thenReturn(List.of(product));

        // two lines of 2 exceed the 3 on hand even though neither does alone
        reservationService.handleOrderCreated(orderFor(orderId, List.of(
                new OrderLine(product.getId(), 2, new BigDecimal("10.00")),
                new OrderLine(product.getId(), 2, new BigDecimal("10.00")))));

        assertThat(product.getAvailableQuantity()).isEqualTo(3);
        assertThat(capturedOutbox().getTopic()).isEqualTo(Topics.STOCK_REJECTED);
    }

    @Test
    void alreadyProcessedEventsAreDropped() {
        when(processedEvents.existsById(any())).thenReturn(true);

        reservationService.handleOrderCreated(
                orderFor(UUID.randomUUID(), List.of(new OrderLine(UUID.randomUUID(), 1, BigDecimal.ONE))));

        verify(products, never()).lockAllById(any());
        verify(outbox, never()).save(any());
        verify(processedEvents, never()).save(any());
    }

    @Test
    void anOrderAlreadyReservedIsNotReservedTwice() {
        UUID orderId = UUID.randomUUID();
        when(processedEvents.existsById(any())).thenReturn(false);
        when(reservations.findByOrderId(orderId)).thenReturn(Optional.of(new Reservation(orderId)));

        reservationService.handleOrderCreated(
                orderFor(orderId, List.of(new OrderLine(UUID.randomUUID(), 1, BigDecimal.ONE))));

        verify(products, never()).lockAllById(any());
        verify(outbox, never()).save(any());
        // still recorded so the redelivery is cheap next time
        verify(processedEvents).save(any(ProcessedEvent.class));
    }
}
