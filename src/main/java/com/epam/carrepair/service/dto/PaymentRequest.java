package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST} and {@code PUT /api/work-orders/{id}/payments}. The amount is money with at most two decimals
 * and at most ten integer digits (the {@code NUMERIC(12,2)} column): a value with more decimals or more digits is
 * rejected, never rounded or cut. Whether it fits the balance of the order is a rule of the service (409).
 *
 * @param amount the amount paid, above zero
 */
public record PaymentRequest(
		@NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 10, fraction = 2) BigDecimal amount) {
}
