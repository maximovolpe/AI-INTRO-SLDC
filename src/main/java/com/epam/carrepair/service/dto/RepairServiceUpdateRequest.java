package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/services/{id}}: replaces every field. {@code active=false} retires the entry (it stays
 * readable and referenced lines are untouched, but it cannot be added to new lines).
 */
public record RepairServiceUpdateRequest(
		@NotBlank @Size(max = 50) @Pattern(regexp = CatalogPatterns.CODE, message = CatalogPatterns.CODE_MESSAGE) String code,
		@NotBlank @Size(max = 200) String name,
		@NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 4, fraction = 2) BigDecimal standardHours,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal price,
		@NotNull Boolean active) {
}
