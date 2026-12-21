package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

/** The part with its purchase price; for ADMIN only. */
public record AdminPartResponse(Long id, String sku, String name, BigDecimal purchasePrice, BigDecimal salePrice,
		boolean active) implements PartResponse {
}
