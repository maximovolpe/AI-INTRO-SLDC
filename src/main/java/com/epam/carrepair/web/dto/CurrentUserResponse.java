package com.epam.carrepair.web.dto;

import com.epam.carrepair.domain.Role;

/**
 * The caller as the token describes it; {@code employeeId} is set for staff, {@code customerId} for customers.
 */
public record CurrentUserResponse(String username, Role role, Long accountId, Long employeeId, Long customerId) {
}
