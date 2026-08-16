package com.orderflow.common.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StockRejectedEvent(
        UUID eventId,
        UUID orderId,
        String reason,
        List<UUID> shortProductIds,
        Instant occurredAt) {
}
