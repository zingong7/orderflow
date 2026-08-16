package com.orderflow.inventory.outbox;

import com.orderflow.inventory.domain.OutboxEvent;
import com.orderflow.inventory.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OutboxRelayTest {

    @Mock
    private OutboxEventRepository outbox;
    @Mock
    private KafkaTemplate<String, String> kafka;

    @InjectMocks
    private OutboxRelay relay;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(relay, "batchSize", 100);
        ReflectionTestUtils.setField(relay, "sendTimeoutSeconds", 5);
    }

    private static OutboxEvent event(String topic) {
        return new OutboxEvent("Reservation", "order-1", topic, "{}");
    }

    private static CompletableFuture<SendResult<String, String>> ok() {
        return CompletableFuture.completedFuture(null);
    }

    @Test
    void publishesAndMarksEachRow() {
        OutboxEvent event = event("orderflow.stock.reserved");
        when(outbox.lockUnpublishedBatch(anyInt())).thenReturn(List.of(event));
        when(kafka.send(any(), any(), any())).thenReturn(ok());

        relay.drain();

        verify(kafka).send(eq("orderflow.stock.reserved"), eq("order-1"), eq("{}"));
        assertThat(event.getPublishedAt()).isNotNull();
    }

    @Test
    void emptyBatchTouchesNothing() {
        when(outbox.lockUnpublishedBatch(anyInt())).thenReturn(List.of());

        relay.drain();

        verify(kafka, never()).send(any(), any(), any());
    }

    @Test
    void aFailedSendLeavesTheRowForTheNextTick() {
        OutboxEvent event = event("orderflow.stock.reserved");
        when(outbox.lockUnpublishedBatch(anyInt())).thenReturn(List.of(event));
        when(kafka.send(any(), any(), any()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        relay.drain();

        assertThat(event.getPublishedAt()).isNull();
    }
}
