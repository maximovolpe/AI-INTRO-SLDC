package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/parts/{id}}: replaces every field. {@code active=false} retires the part (it stays readable
 * and referenced lines are untouched, but it cannot be added to new lines).
 */
public record PartUpdateRequest(
		@NotBlank @Size(max = 50) @Pattern(regexp = CatalogPatterns.CODE, message = CatalogPatterns.CODE_MESSAGE) String sku,
		@NotBlank @Size(max = 200) String name,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal purchasePrice,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal salePrice,
		@NotNull Boolean active) {
}
