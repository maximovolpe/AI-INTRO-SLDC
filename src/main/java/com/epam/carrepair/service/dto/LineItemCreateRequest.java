package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;

/**
 * Body of {@code POST /api/work-orders/{id}/line-items}. Exactly one of {@code serviceId} and {@code partId} must be
 * given (checked by the service together with the quantity rule of the kind). The unit price is never taken from the
 * client unless an ADMIN sends {@code unitPrice} as an explicit override; otherwise it is snapshotted from the price
 * list ({@code repair_service.price} for a service, {@code part.sale_price} for a part, never the purchase price).
 *
 * @param quantity    a service line counts whole jobs (at least 1, default 1 when omitted); a part line is greater than
 *                    zero with at most two decimals (for example litres) and is required
 * @param unitPrice   ADMIN only: replaces the snapshotted price, zero or more with at most two decimals; a MECHANIC who
 *                    sends it is refused with 403
 * @param performerId an active employee who did the work; defaults to the caller's own employee. A MECHANIC may only
 *                    name themselves.
 */
public record LineItemCreateRequest(
		@Positive Long serviceId,
		@Positive Long partId,
		@DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal quantity,
		@DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
		@Positive Long performerId) {
}
