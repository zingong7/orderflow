package com.orderflow.order.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * unitPrice is the price the customer was quoted at checkout. Inventory re-checks
 * it against the catalogue when it reserves, so a stale or tampered price is caught
 * there rather than trusted here.
 */
public record CreateOrderLineRequest(
        @NotNull UUID productId,
        @Min(1) int quantity,
        @NotNull @DecimalMin("0.00") BigDecimal unitPrice) {
}
