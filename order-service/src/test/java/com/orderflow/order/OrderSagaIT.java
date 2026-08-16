package com.orderflow.order;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.StockRejectedEvent;
import com.orderflow.common.event.StockReservedEvent;
import com.orderflow.common.event.Topics;
import com.orderflow.common.json.EventJson;
import com.orderflow.order.api.dto.CreateOrderLineRequest;
import com.orderflow.order.api.dto.CreateOrderRequest;
import com.orderflow.order.api.dto.OrderResponse;
import com.orderflow.order.domain.OrderStatus;
import com.orderflow.order.repository.OrderRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Drives the order half of the saga against a real Postgres and a real broker:
 * the outbox has to actually reach Kafka, and an inventory reply has to actually
 * settle the order.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class OrderSagaIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @Container
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.1"));

    @DynamicPropertySource
    static void wireContainers(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private OrderRepository orders;

    private static KafkaConsumer<String, String> consumerFor(String topic) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props);
        consumer.subscribe(List.of(topic));
        return consumer;
    }

    private static void publish(String topic, String key, String payload) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(props)) {
            producer.send(new ProducerRecord<>(topic, key, payload));
            producer.flush();
        }
    }

    private UUID placeOrder(UUID productId, int quantity, String unitPrice) {
        CreateOrderRequest request = new CreateOrderRequest("cust-it",
                List.of(new CreateOrderLineRequest(productId, quantity, new BigDecimal(unitPrice))));

        ResponseEntity<OrderResponse> response =
                rest.postForEntity("/api/orders", request, OrderResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(OrderStatus.PENDING);
        return response.getBody().id();
    }

    @Test
    void placingAnOrderDrainsTheOutboxOntoKafka() {
        UUID productId = UUID.randomUUID();

        try (KafkaConsumer<String, String> consumer = consumerFor(Topics.ORDER_CREATED)) {
            UUID orderId = placeOrder(productId, 2, "10.00");

            OrderCreatedEvent published = await().atMost(Duration.ofSeconds(30))
                    .until(() -> pollFor(consumer, orderId), event -> event != null);

            assertThat(published.orderId()).isEqualTo(orderId);
            assertThat(published.customerId()).isEqualTo("cust-it");
            assertThat(published.totalAmount()).isEqualByComparingTo("20.00");
            assertThat(published.lines()).singleElement().satisfies(line -> {
                assertThat(line.productId()).isEqualTo(productId);
                assertThat(line.quantity()).isEqualTo(2);
            });
        }
    }

    @Test
    void aReservationReplyConfirmsTheOrder() {
        UUID orderId = placeOrder(UUID.randomUUID(), 1, "5.00");

        publish(Topics.STOCK_RESERVED, orderId.toString(), EventJson.write(
                new StockReservedEvent(UUID.randomUUID(), orderId, UUID.randomUUID(), Instant.now())));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(orders.findById(orderId))
                        .get()
                        .extracting("status")
                        .isEqualTo(OrderStatus.CONFIRMED));
    }

    @Test
    void aRejectionReplyRecordsTheReason() {
        UUID orderId = placeOrder(UUID.randomUUID(), 1, "5.00");

        publish(Topics.STOCK_REJECTED, orderId.toString(), EventJson.write(
                new StockRejectedEvent(UUID.randomUUID(), orderId, "insufficient stock",
                        List.of(UUID.randomUUID()), Instant.now())));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(orders.findById(orderId)).get().satisfies(order -> {
                    assertThat(order).hasFieldOrPropertyWithValue("status", OrderStatus.REJECTED);
                    assertThat(order).hasFieldOrPropertyWithValue("rejectionReason", "insufficient stock");
                }));
    }

    @Test
    void aRedeliveredReplyDoesNotFlipASettledOrder() {
        UUID orderId = placeOrder(UUID.randomUUID(), 1, "5.00");

        StockReservedEvent reserved =
                new StockReservedEvent(UUID.randomUUID(), orderId, UUID.randomUUID(), Instant.now());
        publish(Topics.STOCK_RESERVED, orderId.toString(), EventJson.write(reserved));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(orders.findById(orderId)).get()
                        .hasFieldOrPropertyWithValue("status", OrderStatus.CONFIRMED));

        // same event id again, plus a contradicting rejection - neither may take effect
        publish(Topics.STOCK_RESERVED, orderId.toString(), EventJson.write(reserved));
        publish(Topics.STOCK_REJECTED, orderId.toString(), EventJson.write(
                new StockRejectedEvent(UUID.randomUUID(), orderId, "too late", List.of(), Instant.now())));

        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(orders.findById(orderId)).get()
                        .hasFieldOrPropertyWithValue("status", OrderStatus.CONFIRMED));
    }

    private static OrderCreatedEvent pollFor(KafkaConsumer<String, String> consumer, UUID orderId) {
        ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
        for (ConsumerRecord<String, String> record : records) {
            OrderCreatedEvent event = EventJson.read(record.value(), OrderCreatedEvent.class);
            if (event.orderId().equals(orderId)) {
                return event;
            }
        }
        return null;
    }

    @Test
    void healthEndpointIsUp() {
        ResponseEntity<Map> response = rest.getForEntity("/actuator/health", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "UP");
    }
}
