package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A line of an order as ADMIN and MECHANIC see it. {@code serviceId} is set for a service line and {@code partId} for a
 * part line; {@code code} is the service code or the part SKU. It describes the part by its identity and sale price
 * only: the purchase price has no component here, so it cannot leak.
 */
public record LineItemResponse(
		Long id,
		LineItemKind kind,
		Long serviceId,
		Long partId,
		String code,
		String name,
		BigDecimal quantity,
		BigDecimal unitPrice,
		BigDecimal lineTotal,
		WorkOrderEmployeeSummary performer,
		Instant performedAt) {
}
