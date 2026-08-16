package com.orderflow.common.event;

import java.time.Instant;
import java.util.UUID;

public record StockReservedEvent(
        UUID eventId,
        UUID orderId,
        UUID reservationId,
        Instant occurredAt) {
}
