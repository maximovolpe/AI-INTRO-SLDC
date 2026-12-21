package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Body of {@code PUT /api/work-orders/{id}/line-items/{lineId}}. The service or part of a line never changes (delete
 * the line and add another). The quantity is replaced; an omitted {@code unitPrice} or {@code performerId} keeps the
 * stored value, so the snapshot is never silently re-read from the price list.
 *
 * @param quantity    same rule as on create: whole jobs for a service line, greater than zero for a part line
 * @param unitPrice   ADMIN only: a price override; a MECHANIC who sends it is refused with 403
 * @param performerId an active employee; a MECHANIC may only name themselves
 */
public record LineItemUpdateRequest(
		@NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal quantity,
		@DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
		@Positive Long performerId) {
}
