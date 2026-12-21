package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

/** The part without its purchase price; this record has no such component, so the JSON cannot contain it. */
public record MechanicPartResponse(Long id, String sku, String name, BigDecimal salePrice, boolean active)
		implements PartResponse {
}
