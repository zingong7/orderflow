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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Inventory's half of the order saga. Everything below happens in a single
 * transaction: the stock decrement, the reservation record and the reply event
 * all commit together, or none of them do.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ReservationService {

    private static final String AGGREGATE_TYPE = "Reservation";

    private final ProductRepository products;
    private final ReservationRepository reservations;
    private final OutboxEventRepository outbox;
    private final ProcessedEventRepository processedEvents;
    private final ProductCache productCache;

    @Transactional
    public void handleOrderCreated(OrderCreatedEvent event) {
        if (processedEvents.existsById(event.eventId())) {
            log.debug("event {} already processed", event.eventId());
            return;
        }

        // A redelivery with a fresh event id would otherwise reserve the same stock twice.
        if (reservations.findByOrderId(event.orderId()).isPresent()) {
            log.info("order {} already reserved, treating as redelivery", event.orderId());
            processedEvents.save(new ProcessedEvent(event.eventId()));
            return;
        }

        Map<UUID, Integer> required = event.lines().stream()
                .collect(Collectors.groupingBy(
                        OrderLine::productId,
                        LinkedHashMap::new,
                        Collectors.summingInt(OrderLine::quantity)));

        Map<UUID, Product> locked = products.lockAllById(required.keySet()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<UUID> unavailable = required.entrySet().stream()
                .filter(e -> {
                    Product product = locked.get(e.getKey());
                    return product == null || !product.canSatisfy(e.getValue());
                })
                .map(Map.Entry::getKey)
                .toList();

        if (!unavailable.isEmpty()) {
            reject(event, "insufficient stock", unavailable);
        } else {
            List<UUID> repriced = findRepricedLines(event, locked);
            if (!repriced.isEmpty()) {
                reject(event, "quoted price no longer matches catalogue", repriced);
            } else {
                hold(event, required, locked);
            }
        }

        processedEvents.save(new ProcessedEvent(event.eventId()));
    }

    private void hold(OrderCreatedEvent event, Map<UUID, Integer> required, Map<UUID, Product> locked) {
        Reservation reservation = new Reservation(event.orderId());
        required.forEach((productId, quantity) -> {
            locked.get(productId).reserve(quantity);
            reservation.addItem(productId, quantity);
        });
        reservations.save(reservation);

        outbox.save(new OutboxEvent(
                AGGREGATE_TYPE,
                event.orderId().toString(),
                Topics.STOCK_RESERVED,
                EventJson.write(new StockReservedEvent(
                        UUID.randomUUID(), event.orderId(), reservation.getId(), Instant.now()))));

        productCache.evictAfterCommit(required.keySet());
        log.info("reserved {} line(s) for order {}", required.size(), event.orderId());
    }

    private void reject(OrderCreatedEvent event, String reason, List<UUID> offendingProducts) {
        outbox.save(new OutboxEvent(
                AGGREGATE_TYPE,
                event.orderId().toString(),
                Topics.STOCK_REJECTED,
                EventJson.write(new StockRejectedEvent(
                        UUID.randomUUID(), event.orderId(), reason, offendingProducts, Instant.now()))));

        log.info("rejected order {} ({}), products {}", event.orderId(), reason, offendingProducts);
    }

    /**
     * The price the customer was quoted has to still be the catalogue price, so a
     * stale checkout page or a tampered request can't lock in an old amount.
     */
    private List<UUID> findRepricedLines(OrderCreatedEvent event, Map<UUID, Product> locked) {
        return event.lines().stream()
                .filter(line -> {
                    Product product = locked.get(line.productId());
                    return product.getPrice().compareTo(line.unitPrice()) != 0;
                })
                .map(OrderLine::productId)
                .distinct()
                .toList();
    }
}
