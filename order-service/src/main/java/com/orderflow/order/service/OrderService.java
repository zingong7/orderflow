package com.orderflow.order.service;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.OrderLine;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private static final String AGGREGATE_TYPE = "Order";

    private final OrderRepository orders;
    private final OutboxEventRepository outbox;
    private final ProcessedEventRepository processedEvents;

    /**
     * The order row and its outbox row are written in one transaction, so we can
     * never end up having charged an order that no downstream service heard about
     * (or published an event for an order that rolled back).
     */
    @Transactional
    public Order placeOrder(String customerId, List<OrderItem> items) {
        Order order = Order.create(customerId, items);
        orders.save(order);

        OrderCreatedEvent event = new OrderCreatedEvent(
                UUID.randomUUID(),
                order.getId(),
                order.getCustomerId(),
                toLines(order),
                order.getTotalAmount(),
                Instant.now());

        outbox.save(new OutboxEvent(
                AGGREGATE_TYPE,
                order.getId().toString(),
                Topics.ORDER_CREATED,
                EventJson.write(event)));

        log.info("placed order {} for customer {} totalling {}",
                order.getId(), customerId, order.getTotalAmount());
        return order;
    }

    @Transactional
    public void applyStockReserved(StockReservedEvent event) {
        if (isDuplicate(event.eventId())) {
            return;
        }
        orders.findById(event.orderId()).ifPresentOrElse(order -> {
            if (order.getStatus() == OrderStatus.PENDING) {
                order.confirm();
                log.info("order {} confirmed against reservation {}", order.getId(), event.reservationId());
            } else {
                log.debug("ignoring reservation for order {} already in state {}", order.getId(), order.getStatus());
            }
        }, () -> log.warn("reservation for unknown order {}", event.orderId()));

        processedEvents.save(new ProcessedEvent(event.eventId()));
    }

    @Transactional
    public void applyStockRejected(StockRejectedEvent event) {
        if (isDuplicate(event.eventId())) {
            return;
        }
        orders.findById(event.orderId()).ifPresentOrElse(order -> {
            if (order.getStatus() == OrderStatus.PENDING) {
                order.reject(event.reason());
                log.info("order {} rejected: {}", order.getId(), event.reason());
            } else {
                log.debug("ignoring rejection for order {} already in state {}", order.getId(), order.getStatus());
            }
        }, () -> log.warn("rejection for unknown order {}", event.orderId()));

        processedEvents.save(new ProcessedEvent(event.eventId()));
    }

    @Transactional(readOnly = true)
    public Order getOrder(UUID id) {
        return orders.findByIdWithItems(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Order> getOrdersForCustomer(String customerId) {
        return orders.findByCustomerId(customerId);
    }

    private boolean isDuplicate(UUID eventId) {
        if (processedEvents.existsById(eventId)) {
            log.debug("skipping already-processed event {}", eventId);
            return true;
        }
        return false;
    }

    private List<OrderLine> toLines(Order order) {
        return order.getItems().stream()
                .map(i -> new OrderLine(i.getProductId(), i.getQuantity(), i.getUnitPrice()))
                .toList();
    }
}
