package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import com.epam.carrepair.domain.Role;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Full replacement of the editable fields. Setting {@code active} to {@code false} also disables the employee's login.
 */
public record EmployeeUpdateRequest(
		@NotBlank @Size(max = 200) String fullName,
		@NotNull @StaffRole Role role,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal hourlyRate,
		@Size(max = 200) String specialization,
		@NotNull Boolean active) {
}
