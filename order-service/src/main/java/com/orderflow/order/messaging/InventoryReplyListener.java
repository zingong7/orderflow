package com.orderflow.order.messaging;

import com.orderflow.common.event.StockRejectedEvent;
import com.orderflow.common.event.StockReservedEvent;
import com.orderflow.common.event.Topics;
import com.orderflow.common.json.EventJson;
import com.orderflow.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Second half of the order saga: inventory tells us whether the stock it was
 * asked to hold is actually available, and the order settles either way.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class InventoryReplyListener {

    private final OrderService orderService;

    @KafkaListener(topics = Topics.STOCK_RESERVED, groupId = "${spring.kafka.consumer.group-id}")
    public void onStockReserved(String payload) {
        StockReservedEvent event = EventJson.read(payload, StockReservedEvent.class);
        log.debug("stock reserved for order {}", event.orderId());
        orderService.applyStockReserved(event);
    }

    @KafkaListener(topics = Topics.STOCK_REJECTED, groupId = "${spring.kafka.consumer.group-id}")
    public void onStockRejected(String payload) {
        StockRejectedEvent event = EventJson.read(payload, StockRejectedEvent.class);
        log.debug("stock rejected for order {}: {}", event.orderId(), event.reason());
        orderService.applyStockRejected(event);
    }
}
