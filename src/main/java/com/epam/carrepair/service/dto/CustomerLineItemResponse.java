package com.epam.carrepair.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** A line as the customer of the order sees it: what was billed and for how much; employees by name only. */
public record CustomerLineItemResponse(
		Long id,
		LineItemKind kind,
		String code,
		String name,
		BigDecimal quantity,
		BigDecimal unitPrice,
		BigDecimal lineTotal,
		String performerName,
		Instant performedAt) {
}
