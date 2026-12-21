package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import com.epam.carrepair.domain.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param account optional login created together with the employee; without it the employee cannot sign in until
 *                {@code POST /api/employees/{id}/account} is called
 */
public record EmployeeCreateRequest(
		@NotBlank @Size(max = 200) String fullName,
		@NotNull @StaffRole Role role,
		@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal hourlyRate,
		@Size(max = 200) String specialization,
		@Valid EmployeeAccountRequest account) {
}
