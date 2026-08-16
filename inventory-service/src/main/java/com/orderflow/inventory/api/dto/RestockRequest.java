package com.orderflow.inventory.api.dto;

import jakarta.validation.constraints.Min;

public record RestockRequest(@Min(1) int quantity) {
}
