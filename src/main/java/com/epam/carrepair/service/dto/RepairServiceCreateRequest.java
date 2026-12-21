package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/services}. The entry starts active.
 *
 * @param code          unique, stored upper-case; letters, digits and {@code . _ / -} only
 * @param standardHours informational only, greater than zero; it never enters pricing
 * @param price         flat price per job (not per hour), at most two decimals; larger precision is rejected, not
 *                      rounded, so a client never sees a stored price that differs from what it sent
 */
public record RepairServiceCreateRequest(
		@NotBlank @Size(max = 50) @Pattern(regexp = CatalogPatterns.CODE, message = CatalogPatterns.CODE_MESSAGE) String code,
		@NotBlank @Size(max = 200) String name,
		@NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 4, fraction = 2) BigDecimal standardHours,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal price) {
}
