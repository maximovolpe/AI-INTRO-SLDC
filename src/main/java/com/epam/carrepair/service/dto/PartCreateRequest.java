package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/parts}. The entry starts active.
 *
 * @param sku           unique, stored upper-case; letters, digits and {@code . _ / -} only
 * @param purchasePrice what the shop pays; visible to ADMIN only and never charged
 * @param salePrice     what a line item snapshots and charges
 */
public record PartCreateRequest(
		@NotBlank @Size(max = 50) @Pattern(regexp = CatalogPatterns.CODE, message = CatalogPatterns.CODE_MESSAGE) String sku,
		@NotBlank @Size(max = 200) String name,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal purchasePrice,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal salePrice) {
}
