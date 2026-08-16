package com.orderflow.inventory.messaging;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.Topics;
import com.orderflow.common.json.EventJson;
import com.orderflow.inventory.service.ReservationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class OrderEventListener {

    private final ReservationService reservationService;

    @KafkaListener(topics = Topics.ORDER_CREATED, groupId = "${spring.kafka.consumer.group-id}")
    public void onOrderCreated(String payload) {
        OrderCreatedEvent event = EventJson.read(payload, OrderCreatedEvent.class);
        log.debug("received order {} with {} line(s)", event.orderId(), event.lines().size());
        reservationService.handleOrderCreated(event);
    }
}
