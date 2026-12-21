package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

/**
 * A price-list service as seen by ADMIN and MECHANIC (the price is visible to both, read-only for the mechanic).
 *
 * @param standardHours informational only
 * @param price         flat price per job, scale 2
 */
public record RepairServiceResponse(Long id, String code, String name, BigDecimal standardHours, BigDecimal price,
		boolean active) {
}
