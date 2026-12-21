package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import com.epam.carrepair.domain.Role;

/**
 * @param account the employee's login, or {@code null} when the employee has none
 */
public record EmployeeResponse(Long id, String fullName, Role role, BigDecimal hourlyRate, String specialization,
		boolean active, EmployeeAccountResponse account) {
}
