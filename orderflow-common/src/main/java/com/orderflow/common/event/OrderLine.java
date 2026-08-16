package com.orderflow.common.event;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderLine(UUID productId, int quantity, BigDecimal unitPrice) {
}
