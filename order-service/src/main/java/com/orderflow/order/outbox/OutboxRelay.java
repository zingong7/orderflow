package com.orderflow.order.outbox;

import com.orderflow.order.domain.OutboxEvent;
import com.orderflow.order.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Drains the outbox table onto Kafka. Delivery is at-least-once: a broker ack
 * that arrives after the transaction dies will be re-sent on the next tick, which
 * is why every consumer dedupes on event id.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxRelay {

    private final OutboxEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;

    @Value("${orderflow.outbox.batch-size:100}")
    private int batchSize;

    @Value("${orderflow.outbox.send-timeout-seconds:10}")
    private int sendTimeoutSeconds;

    @Scheduled(fixedDelayString = "${orderflow.outbox.poll-interval-ms:500}")
    @Transactional
    public void drain() {
        List<OutboxEvent> batch = outbox.lockUnpublishedBatch(batchSize);
        if (batch.isEmpty()) {
            return;
        }

        int sent = 0;
        for (OutboxEvent event : batch) {
            try {
                kafka.send(event.getTopic(), event.getAggregateId(), event.getPayload())
                        .get(sendTimeoutSeconds, TimeUnit.SECONDS);
                event.markPublished();
                sent++;
            } catch (Exception e) {
                // Stop here rather than rolling back: whatever already went out stays
                // marked published, and this row is picked up again next tick.
                log.error("outbox publish failed for event {} on topic {}, will retry",
                        event.getId(), event.getTopic(), e);
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                break;
            }
        }

        if (sent > 0) {
            log.debug("relayed {} outbox event(s)", sent);
        }
    }
}
