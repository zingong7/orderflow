package com.orderflow.inventory;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.OrderLine;
import com.orderflow.common.event.StockRejectedEvent;
import com.orderflow.common.event.StockReservedEvent;
import com.orderflow.common.event.Topics;
import com.orderflow.common.json.EventJson;
import com.orderflow.inventory.api.dto.CreateProductRequest;
import com.orderflow.inventory.api.dto.ProductView;
import com.orderflow.inventory.repository.ProductRepository;
import com.orderflow.inventory.repository.ReservationRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class ReservationIT extends AbstractInventoryIT {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ProductRepository products;

    @Autowired
    private ReservationRepository reservations;

    private ProductView createProduct(String sku, String price, int quantity) {
        ResponseEntity<ProductView> response = rest.postForEntity(
                "/api/products",
                new CreateProductRequest(sku, "Widget " + sku, new BigDecimal(price), quantity),
                ProductView.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private static void sendOrder(UUID orderId, UUID productId, int quantity, String unitPrice) {
        OrderCreatedEvent event = new OrderCreatedEvent(
                UUID.randomUUID(),
                orderId,
                "cust-it",
                List.of(new OrderLine(productId, quantity, new BigDecimal(unitPrice))),
                new BigDecimal(unitPrice).multiply(BigDecimal.valueOf(quantity)),
                Instant.now());
        publish(Topics.ORDER_CREATED, orderId.toString(), EventJson.write(event));
    }

    @Test
    void anOrderItCanFillDecrementsStockAndRepliesReserved() {
        ProductView product = createProduct("IT-RESERVE-1", "10.00", 5);
        UUID orderId = UUID.randomUUID();

        try (KafkaConsumer<String, String> consumer = consumerFor(Topics.STOCK_RESERVED)) {
            sendOrder(orderId, product.id(), 2, "10.00");

            StockReservedEvent reply = await().atMost(Duration.ofSeconds(30))
                    .until(() -> pollReserved(consumer, orderId), r -> r != null);

            assertThat(reply.orderId()).isEqualTo(orderId);

            assertThat(products.findById(product.id())).get().satisfies(p -> {
                assertThat(p.getAvailableQuantity()).isEqualTo(3);
                assertThat(p.getReservedQuantity()).isEqualTo(2);
            });
            assertThat(reservations.findByOrderId(orderId)).isPresent();
        }
    }

    @Test
    void anOrderItCannotFillIsRejectedAndLeavesStockAlone() {
        ProductView product = createProduct("IT-RESERVE-2", "10.00", 1);
        UUID orderId = UUID.randomUUID();

        try (KafkaConsumer<String, String> consumer = consumerFor(Topics.STOCK_REJECTED)) {
            sendOrder(orderId, product.id(), 99, "10.00");

            StockRejectedEvent reply = await().atMost(Duration.ofSeconds(30))
                    .until(() -> pollRejected(consumer, orderId), r -> r != null);

            assertThat(reply.reason()).isEqualTo("insufficient stock");
            assertThat(reply.shortProductIds()).contains(product.id());

            assertThat(products.findById(product.id())).get()
                    .hasFieldOrPropertyWithValue("availableQuantity", 1);
            assertThat(reservations.findByOrderId(orderId)).isEmpty();
        }
    }

    @Test
    void theSameOrderDeliveredTwiceOnlyReservesOnce() {
        ProductView product = createProduct("IT-RESERVE-3", "10.00", 10);
        UUID orderId = UUID.randomUUID();

        sendOrder(orderId, product.id(), 3, "10.00");

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(products.findById(product.id())).get()
                        .hasFieldOrPropertyWithValue("availableQuantity", 7));

        // redelivery carries a fresh event id, so only the order-level guard stops it
        sendOrder(orderId, product.id(), 3, "10.00");

        await().during(Duration.ofSeconds(5)).atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(products.findById(product.id())).get()
                        .hasFieldOrPropertyWithValue("availableQuantity", 7));
    }

    private static StockReservedEvent pollReserved(KafkaConsumer<String, String> consumer, UUID orderId) {
        ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
        for (ConsumerRecord<String, String> record : records) {
            StockReservedEvent event = EventJson.read(record.value(), StockReservedEvent.class);
            if (orderId.equals(event.orderId())) {
                return event;
            }
        }
        return null;
    }

    private static StockRejectedEvent pollRejected(KafkaConsumer<String, String> consumer, UUID orderId) {
        ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
        for (ConsumerRecord<String, String> record : records) {
            StockRejectedEvent event = EventJson.read(record.value(), StockRejectedEvent.class);
            if (orderId.equals(event.orderId())) {
                return event;
            }
        }
        return null;
    }
}
